package io.github.hamzax82ik.pocketmic.core

import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MicSessionTest {
    private val states = CopyOnWriteArrayList<SessionState>()
    private val receivers = mutableListOf<FakeReceiver>()
    private val sessions = mutableListOf<MicSession>()

    private fun receiver(onHello: (Hello) -> ByteArray = { FakeReceiver.ready(it) }) =
        FakeReceiver(identity.context, onHello).also { receivers += it }

    private fun session(
        receiver: FakeReceiver,
        auth: AuthInfo = AuthInfo("credential", "secret"),
        fingerprint: ByteArray = identity.fingerprint,
        muted: Boolean = false,
        giveUpAfterMs: Long = 60_000,
        linkTimeoutMs: Long = 6000,
        retryDelaysMs: List<Long> = listOf(100, 200, 400),
        connector: Connector = TcpConnector(listOf("127.0.0.1"), receiver.port),
        onPaired: (String) -> Unit = {},
        trace: Trace? = null,
    ) = MicSession(
        SessionConfig(
            fingerprint, "device", "Phone", auth, 48000, muted,
            retryDelaysMs = retryDelaysMs, giveUpAfterMs = giveUpAfterMs, linkTimeoutMs = linkTimeoutMs,
        ),
        connector, { states += it }, onPaired, trace = trace,
    ).also { sessions += it; it.start() }

    @After
    fun cleanUp() {
        sessions.forEach { it.stop() }
        receivers.forEach { it.close() }
    }

    private fun until(timeoutMs: Long = 5000, what: String = "condition", condition: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Timed out waiting for $what. States: $states")
            Thread.sleep(5)
        }
    }

    private fun untilLive() = until(what = "live") { states.lastOrNull() is SessionState.Live }
    private fun untilStopped(ms: Long = 5000): SessionState.Stopped {
        until(ms, "stopped") { states.lastOrNull() is SessionState.Stopped }
        return states.last() as SessionState.Stopped
    }

    @Test
    fun `streams audio, answers pings and says stop`() {
        val laptop = receiver()
        val s = session(laptop)
        untilLive()
        repeat(5) { s.offer(ShortArray(480) { 7 }) }
        until { laptop.frames.count { it.type == MessageType.AUDIO } == 5 }
        laptop.send(Messages.encode(MessageType.PING, Ping.serializer(), Ping(42, true)))
        until { laptop.frames.any { it.type == MessageType.PING && Messages.decode(Ping.serializer(), it) == Ping(42, false) } }
        until { s.stats.roundTripMs > 0 }
        s.stop()
        assertNull(untilStopped().error)
        until { laptop.frames.last().type == MessageType.STOP }
        val count = laptop.hellos.size
        Thread.sleep(500)
        assertEquals("must not reconnect after Stop", count, laptop.hellos.size)
    }

    /** After READY the sound is already waiting, so nothing may be left to do for the first time. */
    @Test
    fun `everything for the first sound is prepared while the laptop still thinks`() {
        val trace = Trace()
        val prepared = { trace.lines().any { " practised " in it } }
        val laptop = receiver { until(what = "the preparation", condition = prepared); FakeReceiver.ready(it) }
        session(laptop, trace = trace)
        untilLive()
        assertTrue(laptop.frames.none { it.type == MessageType.AUDIO })      // it was not sent
    }

    @Test
    fun `pairing token is swapped for the credential on reconnect`() {
        var stored = ""
        val laptop = receiver { FakeReceiver.ready(it, if (it.auth.kind == "token") "fresh" else null) }
        session(laptop, AuthInfo("token", "abc"), onPaired = { stored = it })
        untilLive()
        assertEquals("fresh", stored)
        laptop.cutConnection()
        until { laptop.hellos.size == 2 }
        assertEquals("credential" to "fresh", laptop.hellos[1].auth.let { it.kind to it.value })
    }

    @Test
    fun `mute stops audio at once and survives a reconnect`() {
        val laptop = receiver()
        val s = session(laptop)
        untilLive()
        s.setMuted(true)
        until { states.last() is SessionState.Muted }
        repeat(10) { s.offer(ShortArray(480)) }
        Thread.sleep(200)
        assertTrue(laptop.frames.none { it.type == MessageType.AUDIO })
        assertTrue(laptop.frames.any { it.type == MessageType.MUTE })
        laptop.cutConnection()
        until { laptop.hellos.size == 2 }
        assertTrue(laptop.hellos[1].muted)
        until { states.last() is SessionState.Muted }
        s.setMuted(false)
        untilLive()
        s.offer(ShortArray(480))
        until { laptop.frames.any { it.type == MessageType.AUDIO } }
    }

    @Test
    fun `recovers after the laptop was away and sends no old speech`() {
        val laptop = receiver()
        val s = session(laptop)
        untilLive()
        laptop.goOffline()
        until { states.last() is SessionState.Reconnecting }
        repeat(50) { s.offer(ShortArray(480) { 99 }) }
        Thread.sleep(300)
        laptop.comeBack()
        untilLive()
        s.offer(ShortArray(480) { 5 })
        until { laptop.frames.any { it.type == MessageType.AUDIO } }
        val audio = laptop.frames.first { it.type == MessageType.AUDIO }
        assertArrayEquals(encodeAudioFrame(0, 0, ShortArray(480) { 5 }), encodeFrame(audio.type, audio.payload))
    }

    @Test
    fun `silent link is noticed`() {
        val laptop = receiver().apply { answerPings = false }
        session(laptop, linkTimeoutMs = 700)
        untilLive()
        until(3000) { states.any { it is SessionState.Reconnecting && it.reason.contains("silent") } }
    }

    @Test
    fun `a laptop that stops reading cannot freeze the phone or build up delay`() {
        val laptop = receiver().apply { readAfterReady = false }
        val s = session(laptop)
        untilLive()
        // Feed audio at twice the real speed until the socket is full and frames get dropped.
        until(12_000, "slow link") {
            repeat(4) { s.offer(ShortArray(480)) }
            Thread.sleep(15)
            states.any { it is SessionState.Reconnecting }
        }
        assertTrue(s.stats.framesDropped > 150)
        val before = System.nanoTime()
        s.stop()
        untilStopped(3000)
        assertTrue((System.nanoTime() - before) / 1e6 < 2000)
    }

    @Test
    fun `gives up when the laptop stays away`() {
        val laptop = receiver()
        session(laptop, giveUpAfterMs = 1000)
        untilLive()
        laptop.goOffline()
        assertEquals("gave_up", untilStopped(6000).code)
    }

    @Test
    fun `stop while reconnecting makes no further attempts`() {
        val laptop = receiver()
        val s = session(laptop)
        untilLive()
        laptop.goOffline()
        until { states.last() is SessionState.Reconnecting }
        s.stop()
        assertNull(untilStopped().error)
        laptop.comeBack()
        Thread.sleep(700)
        assertEquals(1, laptop.hellos.size)
    }

    @Test
    fun `refusals are final and explained`() {
        for (code in listOf("auth_failed", "busy", "bad_version")) {
            states.clear()
            val laptop = receiver { FakeReceiver.error(code, false) }
            session(laptop)
            val end = untilStopped()
            assertEquals(code, end.code)
            assertEquals("Message for $code", end.error)
            assertEquals(1, laptop.hellos.size)
        }
    }

    @Test
    fun `temporary laptop problems are retried`() {
        var calls = 0
        val laptop = receiver { if (++calls < 3) FakeReceiver.error("internal", true) else FakeReceiver.ready(it) }
        session(laptop)
        untilLive()
        assertEquals(3, laptop.hellos.size)
    }

    @Test
    fun `stop from the laptop ends the session`() {
        val laptop = receiver()
        session(laptop)
        untilLive()
        laptop.send(Messages.encode(MessageType.STOP, Stop.serializer(), Stop("user")))
        assertEquals("stopped_by_laptop", untilStopped().code)
        Thread.sleep(300)
        assertEquals(1, laptop.hellos.size)
    }

    @Test
    fun `changed certificate is refused before anything secret is sent`() {
        val laptop = receiver()
        session(laptop, fingerprint = TestIdentity().fingerprint)
        assertEquals("wrong_receiver", untilStopped().code)
        assertTrue(laptop.hellos.isEmpty())
    }

    @Test
    fun `fingerprint can be read without logging in`() {
        val laptop = receiver()
        assertArrayEquals(identity.fingerprint, PinnedTls.readFingerprint(Socket("127.0.0.1", laptop.port)))
        assertTrue(laptop.hellos.isEmpty())
        assertThrows(Exception::class.java) { TcpConnector(emptyList(), 1).connect(Dial()) }
    }

    @Test
    fun `works over plain streams like a bluetooth socket`() {
        val laptop = receiver()
        val s = session(laptop, connector = {
            val tcp = Socket("127.0.0.1", laptop.port)
            StreamSocket(tcp.getInputStream(), tcp.getOutputStream(), tcp)
        })
        untilLive()
        repeat(3) { s.offer(ShortArray(480)) }
        until { laptop.frames.count { it.type == MessageType.AUDIO } == 3 }
        laptop.cutConnection()
        until { laptop.hellos.size == 2 }
    }

    @Test
    fun `twenty starts and stops leave no threads behind`() {
        val laptop = receiver()
        repeat(20) {
            states.clear()
            val s = session(laptop)
            untilLive()
            s.offer(ShortArray(480))
            s.stop()
            untilStopped()
        }
        until(3000, "threads to end") { Thread.getAllStackTraces().keys.none { it.name.startsWith("pocketmic-") } }
        assertFalse(laptop.hellos.size != 20)
    }

    @Test
    fun `thirty seconds of sound arrive complete and in order`() {
        val laptop = receiver()
        val s = session(laptop)
        untilLive()
        // Every frame carries its own number, so a lost, repeated or swapped frame is noticed.
        for (i in 1..3000) {
            s.offer(ShortArray(480) { i.toShort() })
            until { s.stats.framesSent >= i - 5 }              // as fast as possible, but the queue never overflows
        }
        until { laptop.frames.count { it.type == MessageType.AUDIO } == 3000 }
        laptop.frames.filter { it.type == MessageType.AUDIO }.forEachIndexed { i, frame ->
            assertArrayEquals(encodeAudioFrame(i, i * 480L, ShortArray(480) { (i + 1).toShort() }), encodeFrame(frame.type, frame.payload))
        }
        assertEquals(0, s.stats.framesDropped)
        assertEquals(1, s.stats.connections)
    }

    @Test
    fun `thirty reconnects stay muted and leak neither sound nor threads`() {
        val laptop = receiver()
        val s = session(laptop, retryDelaysMs = listOf(40))
        fun audio() = laptop.frames.filter { it.type == MessageType.AUDIO }
        untilLive()
        s.offer(ShortArray(480) { 1234 })
        until { audio().size == 1 }
        s.setMuted(true)
        until { states.last() is SessionState.Muted }
        repeat(30) { round ->
            laptop.cutConnection()
            repeat(20) { s.offer(ShortArray(480) { 28000 }) }
            until { s.stats.connections >= round + 2 && states.last() is SessionState.Muted }
            assertTrue(laptop.hellos.last().muted)
            assertEquals(1, audio().size)
        }
        s.setMuted(false)
        untilLive()
        s.offer(ShortArray(480) { 5678 })
        until { audio().size == 2 }
        assertArrayEquals(ShortArray(480) { 5678 }.let { encodeAudioFrame(0, 0, it) }, encodeFrame(MessageType.AUDIO, audio().last().payload))
        s.stop()
        until(what = "threads to end") { Thread.getAllStackTraces().keys.none { it.name.startsWith("pocketmic-") } }
    }

    private companion object {
        val identity = TestIdentity()
    }
}
