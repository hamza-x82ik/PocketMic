package io.github.hamzax82ik.pocketmic.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 60 second limit and Stop must work even when connecting hangs. Most tests
 * use a clock that only moves when the test says so.
 */
class SessionDeadlineTest {
    private val states = CopyOnWriteArrayList<SessionState>()
    private val now = AtomicLong(5_000_000_000)
    private val toClose = mutableListOf<Closeable>()
    private val release = CountDownLatch(1)

    private fun advance(ms: Long) = now.addAndGet(ms * 1_000_000)

    private fun session(
        connector: Connector,
        auth: AuthInfo = AuthInfo("credential", "secret"),
        giveUpAfterMs: Long = 60_000,
        retryDelaysMs: List<Long> = listOf(20),
        clock: () -> Long = now::get,
        onPaired: (String) -> Unit = {},
    ) = MicSession(
        SessionConfig(identity.fingerprint, "device", "Phone", auth, 48000, retryDelaysMs = retryDelaysMs, giveUpAfterMs = giveUpAfterMs),
        connector, { states += it }, onPaired, clock,
    ).also { s -> toClose += Closeable { s.stop() }; s.start() }

    private fun receiver(onHello: (Hello) -> ByteArray = { FakeReceiver.ready(it) }) =
        FakeReceiver(identity.context, onHello).also { toClose += it }

    @After
    fun cleanUp() {
        release.countDown()
        toClose.forEach { it.close() }
    }

    private fun until(what: String, ms: Long = 5000, condition: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Timed out waiting for $what. States: $states")
            Thread.sleep(2)
        }
    }

    private fun stoppedWithin(ms: Long): SessionState.Stopped {
        until("the end of the session", ms) { states.lastOrNull() is SessionState.Stopped }
        return states.last() as SessionState.Stopped
    }

    /** Imitates a Bluetooth call that ignores everything until the test releases it. */
    private fun hangingConnector(entered: CountDownLatch, then: () -> Socket = { throw IOException("offline") }) = Connector {
        entered.countDown()
        release.await(20, TimeUnit.SECONDS)
        then()
    }

    @Test
    fun `gives up exactly at the limit while a dial hangs`() {
        val entered = CountDownLatch(1)
        session(hangingConnector(entered))
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        advance(59_999)
        Thread.sleep(500)                                  // the guard looks at the clock five times per second
        assertFalse("ended too early: $states", states.any { it is SessionState.Stopped })
        advance(1)
        assertEquals("gave_up", stoppedWithin(1000).code)
    }

    @Test
    fun `all attempts and pauses share one limit`() {
        var attempts = 0
        session({ attempts++; advance(7000); throw IOException("offline") })
        assertEquals("gave_up", stoppedWithin(3000).code)
        // 8 attempts take 56 s. The ninth starts in time and is over after 63 s.
        assertEquals(9, attempts)
    }

    @Test
    fun `a slow laptop is accepted just before the limit and refused at the limit`() {
        for ((spentMs, accepted) in listOf(59_999L to true, 60_000L to false)) {
            states.clear()
            val helloSeen = CountDownLatch(1)
            val answer = CountDownLatch(1)
            val laptop = receiver { helloSeen.countDown(); answer.await(5, TimeUnit.SECONDS); FakeReceiver.ready(it) }
            val s = session(TcpConnector(listOf("127.0.0.1"), laptop.port))
            assertTrue(helloSeen.await(5, TimeUnit.SECONDS))
            advance(spentMs)
            answer.countDown()
            if (accepted) {
                until("live after $spentMs ms") { states.lastOrNull() is SessionState.Live }
                advance(120_000)                           // a working connection has no limit
                Thread.sleep(400)
                assertTrue("$states", states.last() is SessionState.Live)
            } else {
                assertEquals("gave_up", stoppedWithin(1000).code)
            }
            Thread.sleep(200)
            assertEquals("$states", accepted, states.any { it is SessionState.Live })
            s.stop()
            stoppedWithin(1000)                            // its last report must not reach the next round
        }
    }

    @Test
    fun `only a working connection starts a new minute`() {
        var online = true
        val laptop = receiver { if (online) FakeReceiver.ready(it) else FakeReceiver.error("internal", true) }
        session(TcpConnector(listOf("127.0.0.1"), laptop.port))
        until("live") { states.lastOrNull() is SessionState.Live }
        advance(50_000)
        online = false
        laptop.cutConnection()
        until("some refused attempts") { laptop.hellos.size > 4 }
        advance(59_000)                                    // the laptop answers, but that does not count
        val before = laptop.hellos.size
        until("another attempt") { laptop.hellos.size > before + 1 }
        assertFalse(states.any { it is SessionState.Stopped })
        advance(1000)
        assertEquals("gave_up", stoppedWithin(1000).code)
    }

    @Test
    fun `stop ends a hanging dial, and a late connection is closed`() {
        val laptop = receiver()
        val entered = CountDownLatch(1)
        var late: Socket? = null
        val s = session(hangingConnector(entered) { Socket("127.0.0.1", laptop.port).also { late = it } })
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        val before = System.nanoTime()
        s.stop()
        assertTrue("stop() must not block", System.nanoTime() - before < 100_000_000)
        assertNull(stoppedWithin(500).error)
        val count = states.size
        release.countDown()
        until("the late socket to be closed") { late?.isClosed == true }
        until("the thread to end") { Thread.getAllStackTraces().keys.none { it.name == "pocketmic-net" } }
        assertEquals("nothing may follow Stopped: $states", count, states.size)
        assertTrue(laptop.hellos.isEmpty())
    }

    @Test
    fun `stop closes the pending bluetooth socket`() {
        val entered = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val s = session({ dial ->
            // Like BluetoothSocket: connect() blocks until another thread calls close().
            dial.own(Closeable { closed.countDown() })
            entered.countDown()
            closed.await()
            throw IOException("socket closed")
        })
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        s.stop()
        assertTrue("pending socket still open", closed.await(1, TimeUnit.SECONDS))
        assertNull(stoppedWithin(500).error)
        until("the thread to end") { Thread.getAllStackTraces().keys.none { it.name == "pocketmic-net" } }
    }

    @Test
    fun `stop during the pause between two attempts`() {
        val s = session({ throw IOException("offline") }, retryDelaysMs = listOf(60_000))
        until("the pause") { states.lastOrNull() is SessionState.Reconnecting }
        s.stop()
        assertNull(stoppedWithin(500).error)
        until("the threads to end") { Thread.getAllStackTraces().keys.none { it.name.startsWith("pocketmic-") } }
    }

    @Test
    fun `a connection whose write hangs is reported and given up`() {
        // Streams that stop working completely: close() does not wake a waiting write, as with a broken driver.
        val laptop = receiver { FakeReceiver.ready(it) }
        val hang = CountDownLatch(1)
        var dials = 0
        val s = session({
            if (dials++ > 0) throw IOException("offline")
            val tcp = Socket("127.0.0.1", laptop.port)
            StreamSocket(tcp.getInputStream(), HangingOutput(tcp.getOutputStream(), hang, release), tcp)
        })
        until("live") { states.lastOrNull() is SessionState.Live }
        hang.countDown()
        repeat(3) { s.offer(ShortArray(480)) }
        Thread.sleep(100)
        laptop.cutConnection()
        until("the interruption to be shown") { states.last() is SessionState.Reconnecting }
        advance(60_000)
        assertEquals("gave_up", stoppedWithin(1000).code)
        s.offer(ShortArray(480))                           // must be ignored, not queued
    }

    @Test
    fun `rapid starts and stops never mix`() {
        val laptop = receiver()
        repeat(25) { round ->
            val own = CopyOnWriteArrayList<SessionState>()
            val s = MicSession(
                SessionConfig(identity.fingerprint, "device", "Phone", AuthInfo("credential", "secret"), 48000),
                TcpConnector(listOf("127.0.0.1"), laptop.port), { own += it },
            )
            s.start()
            Thread.sleep(round * 2L)                       // hits every phase from dialing to live
            s.stop()
            until("stop in round $round") { own.lastOrNull() is SessionState.Stopped }
            assertEquals("$own", 1, own.count { it is SessionState.Stopped })
        }
        until("the threads to end") { Thread.getAllStackTraces().keys.none { it.name.startsWith("pocketmic-") } }
    }

    @Test
    fun `real clock, blocking dials`() {
        val before = System.nanoTime()
        session({ Thread.sleep(1000); throw IOException("offline") }, giveUpAfterMs = 2500, clock = System::nanoTime)
        assertEquals("gave_up", stoppedWithin(5000).code)
        val elapsed = (System.nanoTime() - before) / 1_000_000
        println("limit 2500 ms, ended after $elapsed ms")
        assertTrue("ended after $elapsed ms", elapsed in 2500..3000)
    }

    @Test
    fun `pairing has a limit and a late answer is not stored`() {
        val laptop = receiver { Thread.sleep(700); FakeReceiver.ready(it, "fresh") }
        val before = System.nanoTime()
        val result = pairOnce(TcpConnector(listOf("127.0.0.1"), laptop.port), identity.fingerprint, "id", "Phone", AuthInfo("token", "abc"), timeoutMs = 300)
        val elapsed = (System.nanoTime() - before) / 1_000_000
        assertTrue("$elapsed ms", elapsed < 800)
        assertTrue((result as PairResult.Failed).message.contains("in time"))

        val entered = CountDownLatch(1)
        val hanging = pairOnce(hangingConnector(entered), identity.fingerprint, "id", "Phone", AuthInfo("token", "abc"), timeoutMs = 300)
        assertTrue(hanging is PairResult.Failed)
    }

    @Test
    fun `reading the fingerprint has a limit`() {
        // Accepts the connection but never answers the TLS handshake.
        java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1")).use { silent ->
            val before = System.nanoTime()
            val failure = runCatching { fetchFingerprint(TcpConnector(listOf("127.0.0.1"), silent.localPort), timeoutMs = 400) }.exceptionOrNull()
            assertTrue("$failure", failure is IOException)
            assertTrue((System.nanoTime() - before) / 1_000_000 in 350..1500)
        }
        val laptop = receiver()
        assertTrue(fetchFingerprint(TcpConnector(listOf("127.0.0.1"), laptop.port)).contentEquals(identity.fingerprint))
    }

    private class HangingOutput(private val real: OutputStream, private val hang: CountDownLatch, private val release: CountDownLatch) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (hang.count == 0L) release.await(20, TimeUnit.SECONDS)
            real.write(b, off, len)
        }
        override fun flush() = real.flush()
    }

    private companion object {
        val identity = TestIdentity()
    }
}
