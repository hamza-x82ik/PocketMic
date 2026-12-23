package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hamzax82ik.pocketmic.core.AuthInfo
import io.github.hamzax82ik.pocketmic.core.FakeReceiver
import io.github.hamzax82ik.pocketmic.core.Fingerprint
import io.github.hamzax82ik.pocketmic.core.MessageType
import io.github.hamzax82ik.pocketmic.core.PairResult
import io.github.hamzax82ik.pocketmic.core.PinnedTls
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.core.StreamSocket
import io.github.hamzax82ik.pocketmic.core.TcpConnector
import io.github.hamzax82ik.pocketmic.core.pairOnce
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Runs on an emulator or phone. The laptop is simulated on the device itself.
 * These tests replace the stored pairing, so do not run them on a phone in daily use.
 */
class OnDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO,
        *(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()),
    )

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = PairingStore(context)
    private val laptop = FakeReceiver(tls) { FakeReceiver.ready(it, if (it.auth.kind == "credential") null else "fresh") }

    @After
    fun cleanUp() {
        shell("input keyevent KEYCODE_WAKEUP")
        MicService.stop(context)
        laptop.close()
        store.forget()
    }

    private fun shell(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { stream ->
            while (stream.read() >= 0) { /* wait until the command has finished */ }
        }
    }

    /** For people to look at. The build job collects the files. */
    private fun screenshot(name: String) = shell("screencap -p /data/local/tmp/pocketmic-$name.png")

    private fun until(seconds: Int, what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Timed out: $what. State: ${MicService.state.value}")
            Thread.sleep(20)
        }
    }

    private fun audioFrames() = laptop.frames.count { it.type == MessageType.AUDIO }

    private fun saveLaptop() = store.save(
        PairedLaptop("Test", listOf("127.0.0.1"), laptop.port, fingerprint, "secret", null),
    )

    @Test
    fun credentialIsEncryptedAndCanBeReadBack() {
        saveLaptop()
        val loaded = PairingStore(context).load()!!
        assertEquals("secret", loaded.credential)
        assertArrayEquals(fingerprint, loaded.fingerprint)
        val raw = context.getSharedPreferences("pocketmic", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(raw.contains("secret"))
        store.forget()
        assertNull(store.load())
    }

    @Test
    fun pairsWithAndroidsOwnTlsOverTcpAndPlainStreams() {
        assertArrayEquals(fingerprint, PinnedTls.readFingerprint(Socket("127.0.0.1", laptop.port)))
        val auth = AuthInfo("token", "abc")
        val overTcp = pairOnce(TcpConnector(listOf("127.0.0.1"), laptop.port), fingerprint, "id", "Phone", auth)
        assertEquals("fresh", (overTcp as PairResult.Paired).credential)
        // Bluetooth sockets reach the TLS code through StreamSocket.
        val overStreams = pairOnce({
            val tcp = Socket("127.0.0.1", laptop.port)
            StreamSocket(tcp.getInputStream(), tcp.getOutputStream(), tcp)
        }, fingerprint, "id", "Phone", auth)
        assertEquals("fresh", (overStreams as PairResult.Paired).credential)
        val wrong = pairOnce(TcpConnector(listOf("127.0.0.1"), laptop.port), ByteArray(32), "id", "Phone", auth)
        assertTrue(wrong is PairResult.Failed)
        assertEquals(2, laptop.hellos.size)
    }

    @Test
    fun microphoneDeliversCompleteFramesAtRealTimeSpeed() {
        for (rate in listOf(48000, 16000)) {
            val capture = AudioCapture.open(listOf(rate), noiseSuppression = false)
            assertNotNull("microphone at $rate Hz", capture)
            val sizes = CopyOnWriteArrayList<Int>()
            capture!!.start({ sizes += it.size }, {}, {})
            Thread.sleep(3000)
            capture.stop()
            assertTrue("the microphone was not released", capture.awaitReleased(2000))
            assertTrue("$rate Hz delivered ${sizes.size} frames in 3 s", sizes.size in 200..330)
            assertTrue(sizes.all { it == rate / 100 })
            val count = sizes.size
            Thread.sleep(300)
            assertEquals("frames after stop", count, sizes.size)
        }
    }

    @Test
    fun serviceStreamsWithTheScreenOffAndStopReleasesEverything() {
        saveLaptop()
        ActivityScenario.launch(MainActivity::class.java).use {
            MicService.start(context)
            until(15, "live") { MicService.state.value is SessionState.Live }
            until(10, "audio") { audioFrames() > 50 }
            val notifications = context.getSystemService(NotificationManager::class.java)
            until(5, "notification with Mute and Stop") {
                notifications.activeNotifications.singleOrNull()?.notification?.actions?.map { a -> a.title } == listOf("Mute", "Stop")
            }
            Thread.sleep(1000)
            screenshot("live")

            shell("input keyevent KEYCODE_SLEEP")
            until(5, "screen off") { !context.getSystemService(PowerManager::class.java).isInteractive }
            Thread.sleep(2000)
            val before = audioFrames()
            Thread.sleep(20_000)
            val received = audioFrames() - before
            assertTrue("only $received of about 2000 frames with the screen off", received > 1700)

            MicService.toggleMute(context)
            until(5, "mute") { laptop.frames.any { f -> f.type == MessageType.MUTE } }
            Thread.sleep(300)
            val muted = audioFrames()
            Thread.sleep(1000)
            assertEquals("audio while muted", muted, audioFrames())

            laptop.cutConnection()
            until(15, "reconnect") { laptop.hellos.size == 2 }
            assertTrue("mute state after reconnect", laptop.hellos[1].muted)

            MicService.stop(context)
            until(5, "stopped") { MicService.state.value is SessionState.Stopped }
            assertNull((MicService.state.value as SessionState.Stopped).error)
            until(5, "notification removed") {
                notifications.activeNotifications.isEmpty()
            }
            // The microphone is free again.
            AudioCapture.open(listOf(48000), false).let { capture -> assertNotNull(capture); capture!!.stop() }
        }
    }

    @Test
    fun startRightAfterStopGivesAWorkingSession() {
        saveLaptop()
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(4) { round ->
                MicService.start(context)
                until(15, "live in round $round") { MicService.state.value is SessionState.Live }
                MicService.stop(context)
                // Long enough for Stop to be handled, short enough that the old session is still closing.
                until(5, "stop in round $round") { MicService.state.value is SessionState.Stopped }
            }
            MicService.start(context)
            until(15, "live") { MicService.state.value is SessionState.Live }
            Thread.sleep(1500)
            assertTrue("${MicService.state.value}", MicService.state.value is SessionState.Live)
            val before = audioFrames()
            Thread.sleep(1000)
            assertTrue(audioFrames() > before + 50)
        }
    }

    @Test
    fun stopAtAnyMomentOfTheStartReleasesTheMicrophone() {
        saveLaptop()
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(12) { round ->
                MicService.start(context)
                Thread.sleep(round * 25L)                  // from "still opening" to "already live"
                MicService.stop(context)
                until(5, "stop in round $round") { MicService.state.value is SessionState.Stopped }
                assertNull("round $round", (MicService.state.value as SessionState.Stopped).error)
            }
            // The state alone proves nothing: the recording and network threads must be gone as well.
            until(5, "all threads to end") {
                Thread.getAllStackTraces().keys.none { t -> t.name.startsWith("pocketmic-") }
            }
            val frames = audioFrames()
            Thread.sleep(500)
            assertEquals("sound after Stop", frames, audioFrames())
            assertTrue(MicService.state.value is SessionState.Stopped)
        }
    }

    @Test
    fun pairingContinuesWhenThePhoneIsTurned() {
        store.forget()
        FakeReceiver(tls) { Thread.sleep(3000); FakeReceiver.ready(it, "fresh") }.use { slow ->
            val connector = TcpConnector(listOf("127.0.0.1"), slow.port)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                fun <T> model(read: (PairingModel) -> T): T {
                    var value: T? = null
                    scenario.onActivity { value = read(it.pairing) }
                    @Suppress("UNCHECKED_CAST")
                    return value as T
                }
                model { it.host = "127.0.0.1"; it.manual = true; it.lookUp(connector) }
                until(10, "fingerprint") { model { it.fingerprint } != null }
                assertArrayEquals(fingerprint, model { it.fingerprint })
                scenario.recreate()
                assertArrayEquals("the fingerprint was forgotten", fingerprint, model { it.fingerprint })

                model { it.pair(store, connector, fingerprint, AuthInfo("code", "123456"), Transport.WIFI, listOf("127.0.0.1"), slow.port, null) }
                until(5, "HELLO") { slow.hellos.size == 1 }
                scenario.recreate()
                assertTrue("the pairing was cancelled", model { it.busy })
                until(10, "the result") { model { it.paired } == 1 }
                assertNull(model { it.error })
                assertFalse(model { it.busy })
                assertEquals("fresh", PairingStore(context).load()!!.credential)
                assertEquals("must not pair twice", 1, slow.hellos.size)
            }
        }
    }

    @Test
    fun startWithoutPairingExplainsTheProblem() {
        store.forget()
        ActivityScenario.launch(MainActivity::class.java).use {
            MicService.start(context)
            Thread.sleep(1000)
            screenshot("not-paired")
            until(5, "explanation") { (MicService.state.value as? SessionState.Stopped)?.error?.contains("Pair") == true }
        }
    }

    private companion object {
        val fingerprint: ByteArray

        /** Android creates a self-signed certificate for each new Keystore key. */
        val tls: SSLContext

        init {
            val alias = "pocketmic-test-laptop"
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                        .build(),
                )
            }.generateKeyPair()
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            fingerprint = Fingerprint.of(keys.getCertificate(alias).encoded)
            val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, null) }
            // Only this key is wanted, but the app's own AES key in the same store is ignored by TLS.
            tls = SSLContext.getInstance("TLS").apply { init(factory.keyManagers, null, null) }
        }
    }
}
