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
    /** How long one interruption may last, counted from its first moment and including every attempt. */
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
 *
 * Connecting can hang inside Android. So the "guard" thread, not the net thread,
 * enforces the time limit, and [finish] is the only way a session can end. When a
 * hanging call returns later, the session is finished and nothing happens anymore.
 */
class MicSession(
    private val config: SessionConfig,
    private val connector: Connector,
    /** Called in the right order from different threads. Must return quickly. Nothing follows Stopped. */
    private val onState: (SessionState) -> Unit,
    /** Called with the new secret after pairing. Must be stored before the session is used again. */
    private val onPaired: (credential: String) -> Unit = {},
    /** Nanoseconds that never jump. Tests replace it to reach the time limit exactly. */
    private val clock: () -> Long = System::nanoTime,
    /** Only for measurements with the test program. */
    private val trace: Trace? = null,
) {
    private val queue = AudioQueue(trace = trace)
    private val lock = ReentrantLock()
    private val wakeUp = lock.newCondition()
    private var retryNow = false

    // Protected by lock. While there is no working connection, the session ends at the deadline.
    private var interrupted = true
    private var deadline = 0L
    private var dial: Dial? = null
    private var lastReason = "The laptop cannot be reached."

    /** Makes "is the microphone muted?" and "queue this frame" one step. Held only for an instant. */
    private val muteGate = Any()

    @Volatile private var auth = config.auth
    @Volatile private var stopped = false
    @Volatile private var finished = false
    @Volatile private var link: Link? = null
    @Volatile private var framesSent = 0L
    @Volatile private var roundTripMs = 0.0
    @Volatile private var connections = 0
    private var netThread: Thread? = null

    @Volatile var muted = config.startMuted
        private set

    /** Protected by [muteGate]. Sound from before this moment is never sent: the user was muted, or had not started yet. */
    private var openSince = System.nanoTime()

    val stats get() = SessionStats(framesSent, queue.dropped, roundTripMs, connections)

    fun start() {
        check(netThread == null) { "A session can only be started once" }
        lock.withLock { startDeadline() }
        // This thread sends the sound and has at most 100 ms before the queue overflows. So it may go
        // first when the phone is busy, like the thread that reads the microphone.
        netThread = thread(name = "pocketmic-net", isDaemon = true, priority = Thread.MAX_PRIORITY) { run() }
        thread(name = "pocketmic-guard", isDaemon = true) { guard() }
    }

    /**
     * Takes one complete 10 ms frame from the microphone. Never blocks on the network.
     *
     * A frame can arrive here long after it was recorded. What counts is when it was recorded:
     * sound from a muted time is refused, also if the user has unmuted since.
     *
     * @param recordedSince no sample was recorded before this moment. Normally the [FrameNote] of the
     *   recording thread says so. Who offers a frame without one confirms that it is new.
     */
    fun offer(samples: ShortArray, recordedSince: Long = FrameNote.current()?.recordedSince ?: System.nanoTime()): Boolean =
        synchronized(muteGate) {
            if (recordedSince - openSince < 0) {
                FrameNote.current()?.tooOld = true
                trace?.add("refused-old")
                return false
            }
            if (muted || stopped || finished || link?.ready != true) {
                trace?.add(if (muted) "refused-muted" else "refused-not-ready")
                return false
            }
            queue.offer(samples)
            return true
        }

    /** Can be repeated. Only a real change does something, so a second Unmute loses no sound. */
    fun setMuted(value: Boolean) {
        synchronized(muteGate) {
            if (muted == value) return
            if (!value) openSince = System.nanoTime()
            muted = value
            queue.clear()
        }
        queue.wake()
    }

    /** Skips the waiting time, for example when Android reports that Wi-Fi is back. */
    fun retryNow() = lock.withLock {
        retryNow = true
        wakeUp.signalAll()
    }

    /** Stops for good. Never blocks. [onState] reports Stopped after at most about half a second. */
    fun stop() {
        synchronized(muteGate) {
            stopped = true
            queue.clear()
        }
        queue.wake()
        retryNow()
        thread(name = "pocketmic-stop", isDaemon = true) {
            // Only a working connection gets a moment to send STOP.
            if (link?.ready == true) netThread?.join(500)
            finish(SessionState.Stopped(null))
        }
    }

    /** The only way a session ends. Works from any thread, even while another one hangs. */
    private fun finish(end: SessionState.Stopped) {
        val pending = lock.withLock {
            if (finished) return
            finished = true
            wakeUp.signalAll()
            onState(if (stopped) SessionState.Stopped(null) else end)
            dial
        }
        queue.clear()
        queue.wake()
        pending?.cancel()
        link?.close()
    }

    private fun publish(state: SessionState) = lock.withLock {
        if (!finished && !stopped) onState(state)
    }

    private fun startDeadline() {
        interrupted = true
        deadline = clock() + config.giveUpAfterMs * 1_000_000
        wakeUp.signalAll()
    }

    private fun remainingMs() = lock.withLock { (deadline - clock()) / 1_000_000 }

    /** Ends the session when one interruption has lasted too long, whatever the net thread is doing. */
    private fun guard() {
        lock.withLock {
            while (!finished && !isExpired()) {
                if (interrupted) wakeUp.awaitNanos((deadline - clock()).coerceIn(1, 200_000_000)) else wakeUp.await()
            }
        }
        expire()
    }

    private fun isExpired() = lock.withLock { interrupted && clock() - deadline >= 0 }

    private fun expire() {
        val reason = lock.withLock { lastReason }
        finish(
            if (auth.kind == "credential") {
                SessionState.Stopped("Gave up after ${config.giveUpAfterMs / 1000} seconds. $reason", "gave_up")
            } else {
                SessionState.Stopped("Pairing failed: The laptop did not answer in time.", "pairing_failed")
            },
        )
    }

    /** The laptop accepted this connection. Returns false if that came too late. */
    private fun activate(current: Link, ready: Ready): Boolean {
        lock.withLock {
            if (finished || stopped || isExpired()) return false
            interrupted = false
            connections++
            ready.credential?.let {
                auth = AuthInfo("credential", it)
                onPaired(it)
            }
            queue.restart()
            current.touch()
            current.ready = true
            return true
        }
    }

    /** A working connection has ended. From this moment the time limit counts again. */
    private fun connectionEnded(current: Link) {
        lock.withLock {
            if (!current.ready) return
            current.ready = false
            lastReason = current.closeReason ?: "The connection was lost."
            startDeadline()
            if (current.failure == null) publish(SessionState.Reconnecting(lastReason))
        }
    }

    private fun run() {
        var failures = 0
        publish(SessionState.Connecting)
        while (!stopped && !finished) {
            val connectionsBefore = connections
            var reason: String
            try {
                reason = runConnection()
            } catch (e: Refused) {
                if (!e.info.retry) return finish(SessionState.Stopped(e.info.message, e.info.code))
                reason = e.info.message
            } catch (e: WrongReceiverException) {
                return finish(SessionState.Stopped(e.message, "wrong_receiver"))
            } catch (e: EndedByLaptop) {
                return finish(SessionState.Stopped("Stopped on the laptop.", "stopped_by_laptop"))
            } catch (e: IOException) {
                reason = link?.closeReason ?: "The laptop cannot be reached."
            } finally {
                link?.let { it.close(); connectionEnded(it) }
                link = null
                queue.restart()
            }
            if (stopped || finished) break

            // It worked for a while, so the short delays apply again.
            if (connections > connectionsBefore) failures = 0
            // A pairing code works only once. Trying it again would just fail.
            if (auth.kind != "credential") return finish(SessionState.Stopped("Pairing failed: $reason", "pairing_failed"))
            lock.withLock { lastReason = reason }
            if (isExpired()) return expire()
            publish(SessionState.Reconnecting(reason))
            val delay = config.retryDelaysMs[minOf(failures, config.retryDelaysMs.size - 1)]
            failures++
            waitBeforeRetry(delay)
        }
        finish(SessionState.Stopped(null))
    }

    private fun waitBeforeRetry(ms: Long) = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(ms)
        while (!retryNow && !stopped && !finished && left > 0) left = wakeUp.awaitNanos(left)
        retryNow = false
    }

    /** Runs one connection until it ends. Returns or throws the reason. */
    private fun runConnection(): String {
        val attempt = Dial(::remainingMs)
        lock.withLock {
            if (stopped || finished) return "stopped"
            dial = attempt
        }
        // A connection that comes back after the end of the session is closed by own().
        trace?.add("connect")
        val raw = attempt.own(connector.connect(attempt))
        trace?.add("connected")
        val current = Link(raw)
        link = current
        // The watchdog also limits the TLS handshake and the wait for READY.
        thread(name = "pocketmic-watch", isDaemon = true) { watch(current) }

        val tls = PinnedTls.open(raw, config.fingerprint)
        trace?.add("tls")
        val reader = FrameReader(tls.inputStream)
        val output = tls.outputStream
        val mutedAtHello = muted
        val hello = Hello(1, config.deviceId, config.deviceName, auth, "pcm16", config.sampleRate, 1, 10, mutedAtHello)
        output.write(Messages.encode(MessageType.HELLO, Hello.serializer(), hello))

        trace?.add("hello")
        practise()
        val ready = awaitReady(reader)
        trace?.add("ready-read")
        if (!activate(current, ready)) throw IOException("The laptop answered too late.")
        trace?.add("ready-open")
        connector.confirmed()
        trace?.add("confirmed")

        var sentMuted = mutedAtHello
        fun announce() = publish(
            if (sentMuted) SessionState.Muted(ready.receiverName) else SessionState.Live(ready.receiverName),
        )
        fun sendMute() {
            val wantMuted = muted
            if (wantMuted == sentMuted) return
            output.write(Messages.encode(MessageType.MUTE, Mute.serializer(), Mute(wantMuted)))
            sentMuted = wantMuted
            announce()
        }
        announce()
        trace?.add("announced")
        thread(name = "pocketmic-read", isDaemon = true) { receive(reader, current) }

        var nextPing = System.nanoTime()
        while (!stopped && !finished) {
            current.failure?.let { throw it }
            if (current.closed) return current.closeReason ?: "The connection was lost."

            sendMute()
            val now = System.nanoTime()
            if (now - nextPing >= 0) {
                output.write(Messages.encode(MessageType.PING, Ping.serializer(), Ping(now, true)))
                nextPing = now + 2_000_000_000
                trace?.add("ping")
            }
            val pong = current.takePong()
            if (pong != null) output.write(Messages.encode(MessageType.PING, Ping.serializer(), Ping(pong, false)))

            val frame = queue.poll(100) ?: continue
            if (muted) continue
            // The laptop throws sound away until it knows about the Unmute.
            sendMute()
            output.write(encodeAudioFrame(frame.sequence, frame.sampleIndex, frame.samples))
            trace?.add("written", frame.sequence.toLong())
            framesSent++
        }
        output.write(Messages.encode(MessageType.STOP, Stop.serializer(), Stop("user")))
        return "stopped"
    }

    /**
     * Does everything once that sending needs, without sending it. The first time is slow, because the
     * code has to be loaded. After READY the sound is already waiting, and here only the network is.
     */
    private fun practise() {
        Messages.encode(MessageType.PING, Ping.serializer(), Ping(0, true))
        Messages.encode(MessageType.MUTE, Mute.serializer(), Mute(false))
        val trial = AudioQueue().apply { offer(ShortArray(config.sampleRate / 100)) }
        trial.poll(0)?.let { encodeAudioFrame(it.sequence, it.sampleIndex, it.samples) }
        trace?.add("practised")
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
        connectionEnded(current)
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
        // Not left to the net thread, because a write can hang although the socket is closed.
        connectionEnded(current)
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
