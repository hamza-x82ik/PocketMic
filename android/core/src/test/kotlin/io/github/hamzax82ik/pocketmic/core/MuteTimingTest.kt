package io.github.hamzax82ik.pocketmic.core

import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mute in every phase of a connection. The microphone speaks all the time: BEFORE until
 * the moment of the mute, SECRET while muted and FRESH afterwards. The laptop must never
 * receive a SECRET sample, whatever the session says about itself.
 */
class MuteTimingTest {
    private val states = CopyOnWriteArrayList<SessionState>()
    private val laptopAnswers = CountDownLatch(1)
    private var holdAnswer = false
    private val laptop = FakeReceiver(identity.context) {
        if (holdAnswer) laptopAnswers.await(5, TimeUnit.SECONDS)
        FakeReceiver.ready(it)
    }
    private val tcp = TcpConnector(listOf("127.0.0.1"), laptop.port)
    private val voice = Any()
    private var speech = BEFORE
    @Volatile private var speaking = true
    private lateinit var session: MicSession

    private fun create(connector: Connector = tcp, muted: Boolean = false, onState: (SessionState) -> Unit = {}): MicSession {
        session = MicSession(
            SessionConfig(identity.fingerprint, "device", "Phone", AuthInfo("credential", "secret"), 48000, muted, retryDelaysMs = listOf(40)),
            connector, { states += it; onState(it) },
        )
        val s = session
        thread(name = "test-voice", isDaemon = true) {
            while (speaking && s === session) {
                synchronized(voice) { s.offer(ShortArray(480) { speech }) }
                Thread.sleep(1)
            }
        }
        return s
    }

    /** From here on, everything that is said is secret. */
    private fun mute() {
        session.setMuted(true)
        synchronized(voice) { speech = SECRET }
    }

    private fun unmute() {
        synchronized(voice) { speech = FRESH }
        session.setMuted(false)
    }

    @After
    fun cleanUp() {
        speaking = false
        laptopAnswers.countDown()
        session.stop()
        laptop.close()
    }

    private fun until(what: String, ms: Long = 5000, condition: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Timed out waiting for $what. States: $states")
            Thread.sleep(2)
        }
    }

    private fun audio() = laptop.frames.filter { it.type == MessageType.AUDIO }
    private fun heard() = audio().flatMap { frame ->
        val data = ByteBuffer.wrap(frame.payload).order(ByteOrder.LITTLE_ENDIAN)
        data.position(12)
        List((frame.payload.size - 12) / 2) { data.short }.distinct()
    }.toSet()

    private fun assertMutedThenFresh(before: Boolean) {
        until("muted") { states.lastOrNull() is SessionState.Muted }
        Thread.sleep(150)
        val count = audio().size
        Thread.sleep(150)
        assertEquals("sound while muted", count, audio().size)
        unmute()
        until("sound after unmuting") { FRESH in heard() }
        assertFalse("${heard()}", SECRET in heard())
        if (!before) assertEquals("sent before the unmute", setOf(FRESH), heard())
    }

    @Test
    fun `before the session starts`() {
        create()
        mute()
        session.start()
        until("HELLO") { laptop.hellos.size == 1 }
        assertTrue(laptop.hellos[0].muted)
        assertMutedThenFresh(before = false)
    }

    @Test
    fun `while the connection is being made`() {
        val dialing = CountDownLatch(1)
        val network = CountDownLatch(1)
        create({ dial -> dialing.countDown(); network.await(5, TimeUnit.SECONDS); tcp.connect(dial) }).start()
        assertTrue(dialing.await(2, TimeUnit.SECONDS))
        mute()
        network.countDown()
        until("HELLO") { laptop.hellos.size == 1 }
        assertTrue(laptop.hellos[0].muted)
        assertMutedThenFresh(before = false)
    }

    @Test
    fun `during the TLS handshake`() {
        val handshake = CountDownLatch(1)
        val network = CountDownLatch(1)
        create({ dial ->
            val socket = tcp.connect(dial)
            val slow = object : InputStream() {
                private val real = socket.getInputStream()
                override fun read() = real.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    handshake.countDown()                  // the phone waits for the laptop's certificate
                    network.await(5, TimeUnit.SECONDS)
                    return real.read(b, off, len)
                }
            }
            StreamSocket(slow, socket.getOutputStream(), socket)
        }).start()
        assertTrue(handshake.await(2, TimeUnit.SECONDS))
        mute()
        network.countDown()
        until("HELLO") { laptop.hellos.size == 1 }
        assertTrue(laptop.hellos[0].muted)
        assertMutedThenFresh(before = false)
    }

    @Test
    fun `between HELLO and READY`() {
        holdAnswer = true
        create().start()
        until("HELLO") { laptop.hellos.size == 1 }
        assertFalse(laptop.hellos[0].muted)
        mute()
        laptopAnswers.countDown()
        assertMutedThenFresh(before = false)
        assertTrue(laptop.frames.any { it.type == MessageType.MUTE })
    }

    @Test
    fun `at the moment of READY`() {
        // Runs inside the report "Live", so before the first frame can be written.
        create { if (it is SessionState.Live && states.size == 2) mute() }.start()
        assertMutedThenFresh(before = false)
    }

    @Test
    fun `at any moment`() {
        create().start()
        repeat(60) { round ->
            session.stop()
            states.clear()
            laptop.frames.clear()
            synchronized(voice) { speech = BEFORE }
            create().start()
            val own = session
            val end = System.nanoTime() + round * 500_000L
            while (System.nanoTime() < end) Thread.onSpinWait()
            mute()
            until("the muted state in round $round") { states.any { it is SessionState.Muted } }
            Thread.sleep(20)
            assertTrue(own === session)
            assertFalse("round $round: ${heard()}", SECRET in heard())
        }
    }

    @Test
    fun `many quick changes end with the last one`() {
        create().start()
        until("live") { states.lastOrNull() is SessionState.Live }
        repeat(200) { mute(); unmute() }
        mute()
        assertMutedThenFresh(before = true)
    }

    @Test
    fun `failed attempts and a lost connection do not unmute`() {
        var attempts = 0
        create({ dial -> if (attempts++ < 3) throw IOException("offline") else tcp.connect(dial) }).start()
        mute()
        until("muted") { states.lastOrNull() is SessionState.Muted }
        repeat(3) { round ->
            laptop.cutConnection()
            until("connection ${round + 2}") { laptop.hellos.size == round + 2 && states.last() is SessionState.Muted }
        }
        assertTrue(laptop.hellos.all { it.muted })
        assertMutedThenFresh(before = false)
    }

    private companion object {
        val identity = TestIdentity()
        const val BEFORE: Short = 1000
        const val SECRET: Short = 28000
        const val FRESH: Short = 2000
    }
}
