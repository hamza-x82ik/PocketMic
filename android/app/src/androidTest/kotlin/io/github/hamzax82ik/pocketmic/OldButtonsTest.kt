package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hamzax82ik.pocketmic.core.FakeReceiver
import io.github.hamzax82ik.pocketmic.core.MessageType
import io.github.hamzax82ik.pocketmic.core.SessionState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * A button belongs to the session in which it was shown. Pressed later, it must not touch a newer
 * one. The test keeps the real buttons of an old notification and presses them afterwards. The proof
 * is the sound that arrives at the simulated laptop. Nobody is recorded.
 *
 * The second part is about the end: when may the app say that the microphone is off?
 */
class OldButtonsTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO,
        *(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()),
    )

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val store = PairingStore(context)
    private val laptop = FakeReceiver(LaptopIdentity.tls) { FakeReceiver.ready(it) }

    @Volatile private var speech: Short = FRESH
    private val microphones = CopyOnWriteArrayList<PretendMicrophone>()

    /** Opening a microphone, or giving it back, waits here until the test lets it continue. */
    @Volatile private var opening = CountDownLatch(0)
    @Volatile private var releasing = CountDownLatch(0)

    private inner class PretendMicrophone(private val gate: CountDownLatch) : Microphone {
        @Volatile var stopped = false
        @Volatile var started = false
        override val sampleRate = 48000
        override fun start(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit, onFailed: () -> Unit) {
            started = true
            thread(name = "test-microphone", isDaemon = true) {
                while (!stopped) {
                    synchronized(this@OldButtonsTest) { onFrame(ShortArray(480) { speech }) }
                    Thread.sleep(10)
                }
            }
        }
        override fun stop() { stopped = true }
        override fun awaitReleased(ms: Long) = gate.await(ms, TimeUnit.MILLISECONDS)
    }

    @Before
    fun prepare() {
        store.gainDb = 0f
        assertTrue(store.save(PairedLaptop("Test", listOf("127.0.0.1"), laptop.port, LaptopIdentity.fingerprint, "secret", null)))
        MicService.openMicrophone = { _, _ ->
            val gate = opening
            PretendMicrophone(releasing).also { microphones += it; gate.await(20, TimeUnit.SECONDS) }
        }
    }

    @After
    fun cleanUp() {
        opening.countDown()
        releasing.countDown()
        MicService.stop(context)
        until("the end") { MicService.state.value is SessionState.Stopped }
        until("the release") { MicService.released.value }
        MicService.openMicrophone = { rates, noiseSuppression -> AudioCapture.open(rates, noiseSuppression) }
        laptop.close()
        store.forget()
    }

    // ---------- Helpers ----------

    private fun until(what: String, ms: Long = 10_000, condition: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("Timed out: $what. State: ${MicService.state.value}")
            Thread.sleep(10)
        }
    }

    private fun inTheApp(test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { test() }
    private fun say(value: Short) = synchronized(this) { speech = value }
    private fun audio() = laptop.frames.filter { it.type == MessageType.AUDIO }

    /** All different numbers inside the sound that arrived at the laptop. */
    private fun heard() = audio().flatMap { frame ->
        val data = ByteBuffer.wrap(frame.payload).order(ByteOrder.LITTLE_ENDIAN)
        data.position(12)
        List(data.remaining() / 2) { data.short }.distinct()
    }.toSet()

    private fun startLive() {
        MicService.start(context)
        until("live") { MicService.state.value is SessionState.Live }
    }

    private fun stop() {
        MicService.stop(context)
        until("stop") { MicService.state.value is SessionState.Stopped }
    }

    private fun mute() {
        MicService.setMuted(context, true)
        until("the muted state") { MicService.state.value is SessionState.Muted }
    }

    /** A button of the notification as Android itself holds it. */
    private fun button(name: String): PendingIntent {
        fun action() = notifications.activeNotifications.singleOrNull()?.notification?.actions.orEmpty().firstOrNull { it.title == name }
        until("the button $name") { action() != null }
        return action()!!.actionIntent
    }

    /** The Unmute button inside our own card opens a window instead. This finds the existing one and makes none. */
    private fun unmuteInTheCard(session: String): PendingIntent = PendingIntent.getActivity(
        context, 1, UnmuteActivity.intent(context, session), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
    ).also { assertNotNull("the card has no Unmute button", it) }

    private class Buttons(val mute: PendingIntent, val stop: PendingIntent, val unmute: PendingIntent, val unmuteInCard: PendingIntent)

    /** A complete first session. Its buttons are still in our hands when it is over. */
    private fun buttonsOfAnEndedSession(): Buttons {
        startLive()
        val mute = button("Mute")
        val stop = button("Stop")
        mute()
        val all = Buttons(mute, stop, button("Unmute"), unmuteInTheCard(MicService.session!!))
        stop()
        laptop.frames.clear()
        return all
    }

    private fun serviceRuns(): Boolean {
        @Suppress("DEPRECATION") // Still answers for the app's own services.
        val running = context.getSystemService(ActivityManager::class.java).getRunningServices(100)
        return running.any { it.service.className == MicService::class.java.name }
    }

    private fun texts(): List<String> {
        val found = mutableListOf<String>()
        val waiting = ArrayDeque(listOfNotNull(automation.rootInActiveWindow))
        while (waiting.isNotEmpty()) {
            val node = waiting.removeFirst()
            node.refresh()
            found += node.text?.toString().orEmpty()
            for (i in 0 until node.childCount) node.getChild(i)?.let { waiting += it }
        }
        return found
    }

    private fun saysOff() = texts().any { it.startsWith("Mic off") || it == "Off" }

    // ---------- Old buttons ----------

    @Test
    fun anOldUnmuteDoesNotOpenANewerSession() = inTheApp {
        val old = buttonsOfAnEndedSession()
        say(SECRET)
        opening = CountDownLatch(1)
        MicService.start(context)
        MicService.setMuted(context, true)
        until("the mute") { MicService.muted.value }
        old.unmute.send()                                  // while the microphone still opens
        old.unmuteInCard.send()
        Thread.sleep(500)
        opening.countDown()
        until("the muted state") { MicService.state.value is SessionState.Muted }
        repeat(3) { old.unmute.send(); old.unmuteInCard.send() }
        Thread.sleep(1500)
        assertTrue("an old button unmuted the new session", MicService.muted.value && MicService.state.value is SessionState.Muted)
        assertEquals("sound of the new session", emptySet<Short>(), heard())

        // Its own button works, and nothing from before comes with it.
        say(FRESH)
        button("Unmute").send()
        until("sound") { audio().size > 20 }
        assertEquals(setOf(FRESH), heard())
    }

    @Test
    fun theButtonInTheCardStillUnmutesItsOwnSession() = inTheApp {
        startLive()
        mute()
        button("Unmute")                                   // from here on the card has it too
        unmuteInTheCard(MicService.session!!).send()
        until("live") { MicService.state.value is SessionState.Live && !MicService.muted.value }
    }

    @Test
    fun anOldMuteAndAnOldStopDoNotTouchANewerSession() = inTheApp {
        val old = buttonsOfAnEndedSession()
        startLive()
        old.mute.send()
        old.stop.send()
        Thread.sleep(1000)
        assertFalse("an old Mute muted the new session", MicService.muted.value)
        assertTrue("an old Stop ended the new session", MicService.state.value is SessionState.Live)
        val before = audio().size
        until("more sound") { audio().size > before + 20 }

        for ((name, now) in listOf("Mute" to old.mute, "Stop" to old.stop)) assertNotEquals("$name is the old one", now, button(name))
        button("Mute").send()
        until("the muted state") { MicService.state.value is SessionState.Muted }
        button("Stop").send()
        until("stop") { MicService.state.value is SessionState.Stopped }
    }

    @Test
    fun stopAndStartInAHurryKeepTheNewSession() = inTheApp {
        repeat(5) { round ->
            startLive()
            val old = button("Stop")
            val session = MicService.session
            old.send()
            until("stop in round $round") { MicService.state.value is SessionState.Stopped }
            MicService.start(context)
            repeat(3) { old.send() }                       // a finger that taps again and again
            assertNotEquals("the same name twice", session, MicService.session)
            until("live in round $round") { MicService.state.value is SessionState.Live }
            Thread.sleep(200)
            assertTrue("ended by the old button in round $round", MicService.state.value is SessionState.Live)
            stop()
        }
    }

    /** After Android has ended and restarted the app, it knows none of the older names. */
    @Test
    fun aCommandWithoutAKnownSessionDoesNothing() = inTheApp {
        fun strange() {
            for (name in listOf("mute", "unmute", "stop")) context.startService(Intent(context, MicService::class.java).setAction(name))
            MicService.setMuted(context, true, "from-an-earlier-process")
            MicService.stop(context, "from-an-earlier-process")
        }
        strange()
        until("the service to end by itself", 5000) { !serviceRuns() }
        assertEquals(SessionState.Stopped(null), MicService.state.value)

        startLive()
        strange()
        Thread.sleep(700)
        assertTrue("${MicService.state.value}", MicService.state.value is SessionState.Live && !MicService.muted.value)
    }

    @Test
    fun aStartFromAnEarlierProcessOpensNoMicrophone() = inTheApp {
        context.startForegroundService(
            Intent(context, MicService::class.java).setAction("start").setData(MicService.sessionUri("from-an-earlier-process")),
        )
        until("the message") { (MicService.state.value as? SessionState.Stopped)?.error?.contains("Press Start again") == true }
        until("the service to end", 5000) { !serviceRuns() }
        assertTrue("a microphone was opened", microphones.isEmpty())
        startLive()
    }

    // ---------- When is the microphone off? ----------

    @Test
    fun stopWhileTheMicrophoneOpensIsNotCalledOffTooEarly() = inTheApp {
        opening = CountDownLatch(1)
        MicService.start(context)
        until("the microphone to open") { microphones.size == 1 }
        stop()
        // Longer than the 3.5 seconds after which the app used to say it without knowing.
        for (i in 1..8) {
            assertFalse("called released while it was still opening", MicService.released.value)
            assertFalse("the screen says off: ${texts()}", saysOff())
            Thread.sleep(500)
        }
        opening.countDown()
        until("the release") { MicService.released.value }
        assertFalse("it was started after Stop", microphones[0].started)
        until("the screen to say it") { saysOff() }
    }

    @Test
    fun aMicrophoneThatAndroidKeepsIsReportedUntilItIsFree() = inTheApp {
        val gate = CountDownLatch(1)
        releasing = gate
        startLive()
        stop()
        assertFalse(MicService.released.value)
        until("the report") { (MicService.state.value as? SessionState.Stopped)?.error?.contains("not released") == true }
        assertFalse("the screen says off: ${texts()}", saysOff())
        gate.countDown()
        until("the release") { MicService.released.value }
        until("the end of the report") { (MicService.state.value as? SessionState.Stopped)?.error == null }
        until("the screen to say it") { saysOff() }
    }

    @Test
    fun aSlowReleaseDoesNotDisturbTheNextSession() = inTheApp {
        val slow = CountDownLatch(1)
        releasing = slow
        startLive()
        stop()
        releasing = CountDownLatch(0)
        MicService.start(context)
        Thread.sleep(800)
        assertEquals("two microphones at the same time", 1, microphones.size)
        slow.countDown()
        until("live") { MicService.state.value is SessionState.Live }
        assertFalse("a running microphone counts as in use", MicService.released.value)
        Thread.sleep(3000)                                 // the time after which the old session would complain
        assertTrue("${MicService.state.value}", MicService.state.value is SessionState.Live)
        stop()
        until("the release") { MicService.released.value }
        assertNull((MicService.state.value as SessionState.Stopped).error)
    }

    private companion object {
        const val SECRET: Short = 12000
        const val FRESH: Short = 4000
    }
}
