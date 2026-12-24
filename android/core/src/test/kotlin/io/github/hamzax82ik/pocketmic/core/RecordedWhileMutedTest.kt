package io.github.hamzax82ik.pocketmic.core

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sound can be recorded while muted and only arrive in the session after the Unmute. None of it may
 * reach the laptop. The proof is always in the samples that a simulated laptop received over TLS.
 */
class RecordedWhileMutedTest {
    /** Of the newest session only. */
    private var states = CopyOnWriteArrayList<SessionState>()
    private var newest: MicSession? = null
    private val laptop = FakeReceiver(identity.context) { FakeReceiver.ready(it) }
    private val tcp = TcpConnector(listOf("127.0.0.1"), laptop.port)
    private val closing = mutableListOf<() -> Unit>()

    @After
    fun cleanUp() {
        closing.asReversed().forEach { it() }
        laptop.close()
    }

    private fun session(rate: Int, muted: Boolean = true, connector: Connector = tcp): MicSession {
        newest?.let { old -> old.stop(); until("the end of the old session") { states.lastOrNull() is SessionState.Stopped } }
        val own = CopyOnWriteArrayList<SessionState>().also { states = it }
        laptop.frames.clear()
        return MicSession(
            SessionConfig(identity.fingerprint, "id", "Phone", AuthInfo("credential", "x"), rate, muted, retryDelaysMs = listOf(40)),
            connector, { own += it },
        ).also { s ->
            newest = s
            closing += { s.stop() }
            s.start()
            until("the connection") { states.lastOrNull().let { it is SessionState.Muted || it is SessionState.Live } }
        }
    }

    private fun until(what: String, ms: Long = 5000, condition: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Timed out: $what. States: $states")
            Thread.sleep(1)
        }
    }

    private fun audio() = laptop.frames.filter { it.type == MessageType.AUDIO }

    /** Every single sample that arrived, in order. */
    private fun heard() = audio().flatMap { frame ->
        val data = ByteBuffer.wrap(frame.payload).order(ByteOrder.LITTLE_ENDIAN)
        data.position(12)
        List(data.remaining() / 2) { data.short }
    }

    private fun assertOnlyFresh(what: String) {
        val heard = heard()
        assertEquals("$what: muted samples that arrived", 0, heard.count { it == SECRET })
        assertTrue("$what: no fresh sound arrived", heard.contains(FRESH))
    }

    // ---------- The Unmute inside a frame ----------

    @Test
    fun `an unmute at any place inside a frame lets no earlier sample through`() {
        for (rate in RATES) {
            val size = rate / 100
            val s = session(rate)
            val assembler = FrameAssembler(size) { s.offer(it) }
            for (place in listOf(1, size / 4, size / 2, size * 3 / 4, size - 1)) {
                laptop.frames.clear()
                s.setMuted(true)
                assembler.add(ShortArray(place) { SECRET }, place)
                s.setMuted(false)
                repeat(3) { assembler.add(ShortArray(size) { FRESH }, size) }
                until("sound at $rate Hz, place $place") { audio().size == 3 }
                assertEquals("$rate Hz, place $place", List(3 * size) { FRESH }, heard())
                // The rest of the last frame must not disturb the next round.
                s.setMuted(true)
                assembler.add(ShortArray(size) { SECRET }, size)
            }
        }
    }

    @Test
    fun `many small reads around the unmute`() {
        for (rate in RATES) {
            val s = session(rate)
            val assembler = FrameAssembler(rate / 100) { s.offer(it) }
            repeat(20) { round ->
                s.setMuted(true)
                repeat(1 + round) { assembler.add(ShortArray(37) { SECRET }, 37) }
                s.setMuted(false)
                repeat(60) { assembler.add(ShortArray(37) { FRESH }, 37) }
                until("sound in round $round") { heard().contains(FRESH) }
            }
            assertOnlyFresh("$rate Hz")
        }
    }

    @Test
    fun `a frame that is half from before a mute and half from after the unmute is refused`() {
        val s = session(48000, muted = false)
        val before = System.nanoTime()
        s.setMuted(true)
        s.setMuted(false)
        assertFalse(s.offer(ShortArray(480) { SECRET }, recordedSince = before))
        assertTrue(s.offer(ShortArray(480) { FRESH }))
        until("the frame") { audio().size == 1 }
        assertOnlyFresh("a quick mute")
    }

    // ---------- The read that takes long ----------

    /** Delivers SECRET once and holds it back until [release]. Then FRESH, at the speed of a microphone. */
    private inner class HeldRecorder : Recorder {
        val filled = CountDownLatch(1)
        val release = CountDownLatch(1)
        private val stopped = CountDownLatch(1)
        private var reads = 0
        override fun start() = Unit
        override fun read(buffer: ShortArray): Int {
            if (reads++ == 0) {
                buffer.fill(SECRET)
                filled.countDown()
                release.await(10, TimeUnit.SECONDS)
            } else {
                buffer.fill(FRESH)
                if (stopped.await(10, TimeUnit.MILLISECONDS)) return -1
            }
            return buffer.size
        }
        override fun stop() { stopped.countDown(); release.countDown() }
        override fun release() = Unit
    }

    private fun capture(s: MicSession, rate: Int, recorder: Recorder) = CaptureLoop(recorder, rate, { null }).also { loop ->
        closing += { loop.stop(); assertTrue("the microphone was not released", loop.awaitReleased(2000)) }
        loop.start(onFrame = { s.offer(it) }, onFailed = {})
    }

    @Test
    fun `a held read is refused after repeated mutes and unmutes`() {
        for (rate in RATES) {
            val s = session(rate)
            val recorder = HeldRecorder()
            capture(s, rate, recorder)
            assertTrue(recorder.filled.await(2, TimeUnit.SECONDS))
            repeat(5) { s.setMuted(false); s.setMuted(true); s.setMuted(true) }
            s.setMuted(false)
            until("live") { states.last() is SessionState.Live }
            recorder.release.countDown()
            until("sound") { audio().size > 5 }
            assertOnlyFresh("$rate Hz")
        }
    }

    @Test
    fun `a held read is refused after a reconnection`() {
        val s = session(48000)
        val recorder = HeldRecorder()
        capture(s, 48000, recorder)
        assertTrue(recorder.filled.await(2, TimeUnit.SECONDS))
        laptop.goOffline()
        until("the loss") { states.last() is SessionState.Reconnecting }
        s.setMuted(false)                                  // while there is no connection
        laptop.comeBack()
        until("live") { states.last() is SessionState.Live }
        assertFalse(laptop.hellos.last().muted)
        recorder.release.countDown()
        until("sound") { audio().size > 5 }
        assertOnlyFresh("after the reconnection")
    }

    @Test
    fun `a held read is refused after stop`() {
        val s = session(48000)
        val recorder = HeldRecorder()
        val loop = capture(s, 48000, recorder)
        assertTrue(recorder.filled.await(2, TimeUnit.SECONDS))
        s.setMuted(false)
        val before = System.nanoTime()
        loop.stop()
        s.stop()
        assertTrue("Stop must not wait", System.nanoTime() - before < 50_000_000)
        recorder.release.countDown()
        assertTrue(loop.awaitReleased(1000))
        until("the end") { states.last() is SessionState.Stopped }
        assertTrue(audio().isEmpty())
    }

    @Test
    fun `a write that hangs releases no muted sound`() {
        val writing = CountDownLatch(1)
        val network = CountDownLatch(1)
        var hold = false
        val s = session(48000, muted = false, connector = { dial ->
            val socket = tcp.connect(dial)
            val real = socket.getOutputStream()
            StreamSocket(socket.getInputStream(), object : OutputStream() {
                override fun write(b: Int) = real.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (hold) { writing.countDown(); network.await(5, TimeUnit.SECONDS) }
                    real.write(b, off, len)
                }
                override fun flush() = real.flush()
            }, socket)
        })
        until("the first ping") { laptop.frames.any { it.type == MessageType.PING } }
        hold = true
        s.offer(ShortArray(480) { FRESH })
        assertTrue(writing.await(2, TimeUnit.SECONDS))
        val muted = System.nanoTime()
        s.setMuted(true)
        repeat(20) { s.offer(ShortArray(480) { SECRET }) }
        s.setMuted(false)
        repeat(20) { s.offer(ShortArray(480) { SECRET }, recordedSince = muted) }
        repeat(3) { s.offer(ShortArray(480) { FRESH }) }
        hold = false
        network.countDown()
        until("sound") { audio().size >= 4 }
        assertOnlyFresh("after a hanging write")
    }

    // ---------- What must still work ----------

    @Test
    fun `repeated commands change nothing`() {
        val s = session(48000)
        s.setMuted(false)
        val recorded = System.nanoTime()
        repeat(3) { s.setMuted(false) }                    // not a new Unmute: this frame is still good
        assertTrue(s.offer(ShortArray(480) { FRESH }, recordedSince = recorded))
        s.setMuted(true)
        repeat(3) { s.setMuted(true) }
        assertFalse(s.offer(ShortArray(480) { SECRET }))
        assertTrue(s.muted)
    }

    @Test
    fun `the first frame after an unmute is kept by the laptop`() {
        // The laptop throws sound away until MUTE says "false". So that message has to come first.
        repeat(50) { round ->
            val s = session(48000)
            s.setMuted(false)
            s.offer(ShortArray(480) { FRESH })
            until("the frame in round $round") { audio().size == 1 }
            val order = laptop.frames.map { it.type }.filter { it == MessageType.MUTE || it == MessageType.AUDIO }
            assertEquals("round $round", listOf(MessageType.MUTE, MessageType.AUDIO), order)
            s.stop()
        }
    }

    // ---------- A microphone with a buffer, like the one in Android ----------

    /**
     * Speaks SECRET while the user is muted and FRESH otherwise, decided at the moment of recording.
     * The sound needs [delayMs] to reach the buffer. A full buffer keeps the old sound, as in Android.
     */
    private class SimulatedMicrophone(
        private val rate: Int, private val delayMs: Long, private val tellsTime: Boolean, private val saidAt: (Long) -> Short,
    ) : SoundBuffer {
        private val begin = System.nanoTime()
        private val capacity = rate * 80 / 1000
        private val waiting = ArrayDeque<Pair<Short, Long>>()
        private var recorded = 0L
        private var stored = 0L
        private var lastStored = 0L to begin
        @Volatile var stopped = false

        private fun time(sample: Long) = begin + sample * 1_000_000_000 / rate
        private fun fill() {
            while (time(recorded) + delayMs * 1_000_000 <= System.nanoTime()) {
                val at = time(recorded++)
                if (waiting.size == capacity) continue
                waiting.addLast(saidAt(at) to at)
                lastStored = stored++ to at
            }
        }
        override fun take(into: ShortArray, offset: Int, count: Int, wait: Boolean): Int {
            fill()
            while (wait && waiting.size < count && !stopped) { LockSupport.parkNanos(500_000); fill() }
            val n = minOf(count, waiting.size)
            repeat(n) { into[offset + it] = waiting.removeFirst().first }
            return n
        }
        // Like Android: exact for the newest sample. For older ones only right if nothing was lost since.
        override fun recordedAt(sample: Long) =
            if (tellsTime) lastStored.second + (sample - lastStored.first) * 1_000_000_000 / rate else null
    }

    /** Speech, mutes and unmutes in real time. Returns how much fresh sound was lost after each unmute. */
    private fun speak(rate: Int, delayMs: Long, tellsTime: Boolean, stallMs: (Int) -> Long): List<Long> {
        val s = session(rate, muted = false)
        val secret = CopyOnWriteArrayList<LongArray>()     // from, to
        val microphone = SimulatedMicrophone(rate, delayMs, tellsTime) { at ->
            if (secret.any { at >= it[0] && at < it[1] }) SECRET else FRESH
        }
        val firstAccepted = CopyOnWriteArrayList<Long>()
        val unmutedAt = AtomicLong()
        val stall = AtomicLong()
        val recorder = object : Recorder {
            private val reader = BufferReader(microphone)
            override fun start() = reader.started()
            override fun read(buffer: ShortArray): Int {
                if (microphone.stopped) return -1
                stall.getAndSet(0).let { if (it > 0) Thread.sleep(it) }
                return reader.read(buffer)
            }
            override fun recordedSince() = reader.recordedSince
            override fun stop() { microphone.stopped = true }
            override fun release() = Unit
        }
        val loop = CaptureLoop(recorder, rate, { null })
        loop.start(onFrame = {
            if (s.offer(it)) unmutedAt.getAndSet(0).let { at -> if (at != 0L) firstAccepted += (System.nanoTime() - at) / 1_000_000 }
        }, onFailed = {})
        try {
            repeat(6) { round ->
                Thread.sleep(61L + 7 * round)
                s.setMuted(true)
                val interval = longArrayOf(System.nanoTime(), Long.MAX_VALUE)
                secret += interval
                stall.set(stallMs(round))
                Thread.sleep(43L + 11 * round)
                interval[1] = System.nanoTime()
                s.setMuted(false)
                unmutedAt.set(System.nanoTime())
                until("sound after round $round", 2000) { unmutedAt.get() == 0L }
            }
            Thread.sleep(60)
        } finally {
            microphone.stopped = true
            loop.stop()
            s.stop()
            assertTrue(loop.awaitReleased(2000))
        }
        assertOnlyFresh("$rate Hz, delay $delayMs ms, tells its time: $tellsTime")
        return firstAccepted.toList()
    }

    @Test
    fun `sound waiting in the buffer of the device is not sent`() {
        for (rate in RATES) for (delay in listOf(0L, 25L)) {
            val lost = speak(rate, delay, tellsTime = true) { 0 }
            println("UNMUTE rate=$rate deviceDelayMs=$delay firstFreshFrameMs=$lost")
            assertTrue("fresh sound came too late: $lost ms", lost.sorted()[lost.size / 2] <= delay + 60)
        }
    }

    @Test
    fun `a busy phone sends nothing that waited in the full buffer`() {
        // Longer than the buffer, so it is full of muted sound when the reader comes back.
        for (rate in RATES) speak(rate, delayMs = 25, tellsTime = true) { if (it % 2 == 0) 170 else 30 }
    }

    @Test
    fun `a device that does not tell its delay is treated carefully`() {
        for (rate in RATES) {
            val lost = speak(rate, delayMs = 60, tellsTime = false) { 0 }
            println("UNMUTE rate=$rate deviceDelayMs=unknown firstFreshFrameMs=$lost")
        }
    }

    private companion object {
        val identity = TestIdentity()
        val RATES = listOf(16000, 44100, 48000)
        const val SECRET: Short = 12345
        const val FRESH: Short = 4000
    }
}
