package io.github.hamzax82ik.pocketmic.core

import java.io.IOException
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

sealed interface SessionState {
    data object Connecting : SessionState
    data class Live(val receiverName: String) : SessionState
    data class Muted(val receiverName: String) : SessionState

    /** The link is down. The app keeps trying for up to 60 seconds. */
    data class Reconnecting(val reason: String) : SessionState

    /** Finished for good. [error] is null when the user pressed Stop. */
    data class Stopped(val error: String?, val code: String? = null) : SessionState
}

class SessionConfig(
    val fingerprint: ByteArray,
    val deviceId: String,
    val deviceName: String,
    /** What to log in with. Replaced by the reconnect credential after pairing. */
    val auth: AuthInfo,
    val sampleRate: Int,
    val startMuted: Boolean = false,
    /** Seconds between attempts. The last one repeats. */
    val retryDelaysMs: List<Long> = listOf(1000, 2000, 4000, 8000),
    val giveUpAfterMs: Long = 60_000,
    val linkTimeoutMs: Long = 6000,
)

class SessionStats(val framesSent: Long, val framesDropped: Long, val roundTripMs: Double, val connections: Int)

/**
 * One user-started microphone session. It connects, authenticates, streams and
 * reconnects until [stop] is called, the laptop refuses it, or the link stays
 * down for 60 seconds.
 *
 * Threads: the capture thread calls [offer]. The "net" thread connects and
 * writes. For each connection a "read" thread receives and a "watch" thread
 * closes the socket if the link goes silent, which also unblocks a stuck write.
 */
class MicSession(
    private val config: SessionConfig,
    private val connector: Connector,
    private val onState: (SessionState) -> Unit,
    /** Called with the new secret after pairing. Must be stored before the session is used again. */
    private val onPaired: (credential: String) -> Unit = {},
) {
    private val queue = AudioQueue()
    private val lock = ReentrantLock()
    private val wakeUp = lock.newCondition()
    private var retryNow = false

    @Volatile private var auth = config.auth
    @Volatile private var stopped = false
    @Volatile private var link: Link? = null
    @Volatile private var framesSent = 0L
    @Volatile private var roundTripMs = 0.0
    @Volatile private var connections = 0
    private var netThread: Thread? = null

    @Volatile var muted = config.startMuted
        private set

    val stats get() = SessionStats(framesSent, queue.dropped, roundTripMs, connections)

    fun start() {
        check(netThread == null) { "A session can only be started once" }
        netThread = thread(name = "pocketmic-net", isDaemon = true) { run() }
    }

    /** Takes one complete 10 ms frame from the microphone. Never blocks on the network. */
    fun offer(samples: ShortArray) {
        if (!muted && link?.ready == true) queue.offer(samples)
    }

    fun setMuted(value: Boolean) {
        muted = value
        queue.clear()
        queue.wake()
    }

    /** Skips the waiting time, for example when Android reports that Wi-Fi is back. */
    fun retryNow() = lock.withLock {
        retryNow = true
        wakeUp.signalAll()
    }

    /** Stops for good. Returns quickly; [onState] reports Stopped when finished. */
    fun stop() {
        stopped = true
        queue.clear()
        queue.wake()
        retryNow()
        // Gives the net thread a moment to send STOP, then closes even a stuck connection.
        thread(name = "pocketmic-stop", isDaemon = true) {
            netThread?.join(500)
            link?.close()
        }
    }

    private fun run() {
        var failures = 0
        var downSince = System.nanoTime()
        var end = SessionState.Stopped(null)
        onState(SessionState.Connecting)
        while (!stopped) {
            val connectionsBefore = connections
            var reason: String
            try {
                reason = runConnection()
            } catch (e: Refused) {
                if (!e.info.retry) {
                    end = SessionState.Stopped(e.info.message, e.info.code)
                    break
                }
                reason = e.info.message
            } catch (e: WrongReceiverException) {
                end = SessionState.Stopped(e.message, "wrong_receiver")
                break
            } catch (e: EndedByLaptop) {
                end = SessionState.Stopped("Stopped on the laptop.", "stopped_by_laptop")
                break
            } catch (e: IOException) {
                reason = link?.closeReason ?: "The laptop cannot be reached."
            } finally {
                link?.close()
                link = null
                queue.restart()
            }
            if (stopped) break

            if (connections > connectionsBefore) {
                // It worked for a while, so this is a new interruption.
                failures = 0
                downSince = System.nanoTime()
            }
            // A pairing code works only once. Trying it again would just fail.
            if (auth.kind != "credential") {
                end = SessionState.Stopped("Pairing failed: $reason", "pairing_failed")
                break
            }
            val downMs = (System.nanoTime() - downSince) / 1_000_000
            if (downMs >= config.giveUpAfterMs) {
                end = SessionState.Stopped("Gave up after ${config.giveUpAfterMs / 1000} seconds. $reason", "gave_up")
                break
            }
            onState(SessionState.Reconnecting(reason))
            val delay = config.retryDelaysMs[minOf(failures, config.retryDelaysMs.size - 1)]
            failures++
            waitBeforeRetry(minOf(delay, config.giveUpAfterMs - downMs))
        }
        onState(end)
    }

    private fun waitBeforeRetry(ms: Long) = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(ms)
        while (!retryNow && !stopped && left > 0) left = wakeUp.awaitNanos(left)
        retryNow = false
    }

    /** Runs one connection until it ends. Returns or throws the reason. */
    private fun runConnection(): String {
        val raw = connector.connect()
        val current = Link(raw)
        link = current
        if (stopped) return "stopped"
        // The watchdog also limits the TLS handshake and the wait for READY.
        thread(name = "pocketmic-watch", isDaemon = true) { watch(current) }

        val tls = PinnedTls.open(raw, config.fingerprint)
        val reader = FrameReader(tls.inputStream)
        val output = tls.outputStream
        val mutedAtHello = muted
        val hello = Hello(1, config.deviceId, config.deviceName, auth, "pcm16", config.sampleRate, 1, 10, mutedAtHello)
        output.write(Messages.encode(MessageType.HELLO, Hello.serializer(), hello))

        val ready = awaitReady(reader)
        ready.credential?.let {
            auth = AuthInfo("credential", it)
            onPaired(it)
        }
        connections++
        queue.restart()
        current.touch()
        current.ready = true

        var sentMuted = mutedAtHello
        fun announce() = onState(
            if (sentMuted) SessionState.Muted(ready.receiverName) else SessionState.Live(ready.receiverName),
        )
        announce()
        thread(name = "pocketmic-read", isDaemon = true) { receive(reader, current) }

        var nextPing = System.nanoTime()
        while (!stopped) {
            current.failure?.let { throw it }
            if (current.closed) return current.closeReason ?: "The connection was lost."

            val wantMuted = muted
            if (wantMuted != sentMuted) {
                output.write(Messages.encode(MessageType.MUTE, Mute.serializer(), Mute(wantMuted)))
                sentMuted = wantMuted
                announce()
            }
            val now = System.nanoTime()
            if (now - nextPing >= 0) {
                output.write(Messages.encode(MessageType.PING, Ping.serializer(), Ping(now, true)))
                nextPing = now + 2_000_000_000
            }
            val pong = current.takePong()
            if (pong != null) output.write(Messages.encode(MessageType.PING, Ping.serializer(), Ping(pong, false)))

            val frame = queue.poll(100) ?: continue
            if (muted) continue
            output.write(encodeAudioFrame(frame.sequence, frame.sampleIndex, frame.samples))
            framesSent++
        }
        output.write(Messages.encode(MessageType.STOP, Stop.serializer(), Stop("user")))
        return "stopped"
    }

    private fun awaitReady(reader: FrameReader): Ready {
        while (true) {
            val frame = reader.read() ?: throw IOException("Closed before READY")
            when (frame.type) {
                MessageType.READY -> {
                    val ready = Messages.decode(Ready.serializer(), frame)
                    if (ready.version != 1 || ready.codec != "pcm16" || ready.sampleRate != config.sampleRate ||
                        ready.channels != 1 || ready.frameMs != 10
                    ) throw ProtocolException("The laptop confirmed a different audio format")
                    return ready
                }
                MessageType.ERROR -> throw Refused(Messages.decode(ErrorInfo.serializer(), frame))
                MessageType.STOP -> throw EndedByLaptop()
                MessageType.PING -> Unit
                else -> throw ProtocolException("Unexpected message ${frame.type} before READY")
            }
        }
    }

    private fun receive(reader: FrameReader, current: Link) {
        try {
            while (true) {
                val frame = reader.read() ?: break
                current.touch()
                when (frame.type) {
                    MessageType.PING -> {
                        val ping = Messages.decode(Ping.serializer(), frame)
                        if (ping.reply) {
                            // Only the net thread writes, so it sends the answer.
                            current.putPong(ping.id)
                            queue.wake()
                        } else {
                            roundTripMs = (System.nanoTime() - ping.id) / 1e6
                        }
                    }
                    MessageType.STOP -> throw EndedByLaptop()
                    MessageType.ERROR -> throw Refused(Messages.decode(ErrorInfo.serializer(), frame))
                    else -> throw ProtocolException("Unexpected message ${frame.type}")
                }
            }
        } catch (e: IOException) {
            if (e is Refused || e is EndedByLaptop) current.failure = e
        }
        current.close("The connection was lost.")
        queue.wake()
    }

    private fun watch(current: Link) {
        val started = System.nanoTime()
        var droppedBefore = queue.dropped
        var windowStart = started
        while (!current.closed) {
            Thread.sleep(250)
            val now = System.nanoTime()
            if (!current.ready) {
                if (now - started > HANDSHAKE_TIMEOUT_NS) current.close("The laptop did not answer.")
                continue
            }
            if (now - current.lastReceived > config.linkTimeoutMs * 1_000_000) {
                current.close("The connection went silent.")
            }
            if (now - windowStart > 3_000_000_000) {
                // Half of all audio had to be dropped: start fresh instead of limping on.
                if (queue.dropped - droppedBefore > 150) current.close("The connection is too slow.")
                droppedBefore = queue.dropped
                windowStart = now
            }
        }
    }

    /** The state of one connection, shared by the net, read and watch threads. */
    private class Link(private val raw: Socket) {
        @Volatile var ready = false
        @Volatile var closed = false
            private set
        @Volatile var closeReason: String? = null
            private set
        @Volatile var failure: IOException? = null
        @Volatile var lastReceived = System.nanoTime()
            private set
        private var pong: Long? = null

        fun touch() { lastReceived = System.nanoTime() }

        @Synchronized fun putPong(id: Long) { pong = id }
        @Synchronized fun takePong(): Long? = pong.also { pong = null }

        /** Closes the raw socket, not the TLS layer, because closing TLS can block. */
        fun close(reason: String? = null) {
            synchronized(this) {
                if (closed) return
                closed = true
                closeReason = reason
            }
            try {
                raw.close()
            } catch (_: IOException) {
            }
        }
    }

    private class Refused(val info: ErrorInfo) : IOException(info.code)
    private class EndedByLaptop : IOException("stopped by laptop")

    private companion object {
        const val HANDSHAKE_TIMEOUT_NS = 8_000_000_000
    }
}
