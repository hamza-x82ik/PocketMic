package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hamzax82ik.pocketmic.core.FakeReceiver
import io.github.hamzax82ik.pocketmic.core.Frame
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Mute must count from the first moment on, also while the microphone is still opening.
 *
 * The test presses the real buttons on the screen and in the notification. A pretend
 * microphone "speaks" numbers instead of recording anybody, and the test looks at the
 * numbers that arrive at the simulated laptop. What the app shows is checked as well,
 * but it is never the proof.
 */
class MuteAtStartTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO,
        *(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()),
    )

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val store = PairingStore(context)
    @Volatile private var onHello = {}
    private val laptop = FakeReceiver(LaptopIdentity.tls) { onHello(); FakeReceiver.ready(it) }

    /** What the pretend microphones say at the moment. */
    @Volatile private var speech: Short = SECRET
    private val microphones = CopyOnWriteArrayList<PretendMicrophone>()

    /** Opening a microphone waits here until the test lets it continue. */
    @Volatile private var opening = CountDownLatch(0)

    private inner class PretendMicrophone : Microphone {
        private val released = CountDownLatch(1)
        @Volatile var started = false
        @Volatile var stopped = false
        lateinit var onFrame: (ShortArray) -> Unit
        lateinit var onSilenced: (Boolean) -> Unit
        lateinit var onFailed: () -> Unit
        override val sampleRate = 48000

        override fun start(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit, onFailed: () -> Unit) {
            this.onFrame = onFrame
            this.onSilenced = onSilenced
            this.onFailed = onFailed
            started = true
            thread(name = "test-microphone", isDaemon = true) {
                while (!stopped) {
                    // One step, so that a word from before a change cannot come after it.
                    synchronized(this@MuteAtStartTest) { say(speech) }
                    Thread.sleep(10)
                }
            }
        }

        fun say(value: Short) = onFrame(ShortArray(480) { value })
        override fun stop() { stopped = true; released.countDown() }
        override fun awaitReleased(ms: Long) = released.await(ms, TimeUnit.MILLISECONDS)
    }

    @Before
    fun prepare() {
        store.gainDb = 0f
        assertTrue(store.save(PairedLaptop("Test", listOf("127.0.0.1"), laptop.port, LaptopIdentity.fingerprint, "secret", null)))
        MicService.openMicrophone = { _, _ ->
            val gate = opening                             // read first: the test may already prepare the next one
            PretendMicrophone().also {
                microphones += it
                gate.await(20, TimeUnit.SECONDS)
            }
        }
    }

    @After
    fun cleanUp() {
        opening.countDown()
        MicService.stop(context)
        until("the end") { MicService.state.value is SessionState.Stopped }
        MicService.openMicrophone = { rates, noiseSuppression -> AudioCapture.open(rates, noiseSuppression) }
        laptop.close()
        store.forget()
    }

    // ---------- The two places with a Mute button ----------

    private interface Surface {
        /** The text of the button that is shown now. */
        fun shown(): String?
        fun press(text: String)
    }

    private val screen = object : Surface {
        private fun find(vararg texts: String): AccessibilityNodeInfo? {
            val waiting = ArrayDeque(listOfNotNull(automation.rootInActiveWindow))
            while (waiting.isNotEmpty()) {
                val node = waiting.removeFirst()
                node.refresh()                             // Android may hand out an old copy
                if (node.text?.toString().orEmpty().trim() in texts) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let { waiting += it }
            }
            return null
        }

        override fun shown() = when (find("Mute", LONG_UNMUTE)?.text?.toString()?.trim()) {
            "Mute" -> "Mute"
            LONG_UNMUTE -> "Unmute"
            else -> null
        }

        override fun press(text: String) {
            var node: AccessibilityNodeInfo? = null
            until("the button $text on the screen") { find(if (text == "Mute") "Mute" else LONG_UNMUTE).also { node = it } != null }
            while (node?.isClickable == false) node = node!!.parent
            assertTrue("$text is not a button", node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
    }

    private val notification = object : Surface {
        private fun actions() = notifications.activeNotifications.singleOrNull()?.notification?.actions.orEmpty()
        override fun shown() = actions().map { it.title.toString() }.firstOrNull { it != "Stop" }
        fun button(text: String): android.app.PendingIntent {
            until("the button $text in the notification") { actions().any { it.title == text } }
            return actions().first { it.title == text }.actionIntent
        }
        override fun press(text: String) = button(text).send()
    }

    // ---------- Helpers ----------

    private fun reached(ms: Long, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + ms * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) return false
            Thread.sleep(10)
        }
        return true
    }

    private fun until(what: String, ms: Long = 10_000, condition: () -> Boolean) =
        assertTrue("Timed out: $what. State: ${MicService.state.value}", reached(ms, condition))

    private fun audio() = laptop.frames.filter { it.type == MessageType.AUDIO }

    /** All different numbers inside the sound that arrived at the laptop. */
    private fun heard() = audio().flatMap(::samples).toSet()

    private fun samples(frame: Frame): List<Short> {
        val data = ByteBuffer.wrap(frame.payload).order(ByteOrder.LITTLE_ENDIAN)
        data.position(12)                                  // sequence and sample index
        return List((frame.payload.size - 12) / 2) { data.short }.distinct()
    }

    private fun say(value: Short) = synchronized(this) { speech = value }

    private fun startWithHeldMicrophone(count: Int = 1) {
        opening = CountDownLatch(1)
        MicService.start(context)
        until("the microphone to open") { microphones.size == count }
        assertTrue(MicService.state.value is SessionState.Connecting)
    }

    private fun assertOnlyFreshSoundAfterUnmute(surface: Surface) {
        Thread.sleep(800)                                  // the microphone speaks all the time
        assertTrue("the microphone never ran", microphones.last().started)
        assertEquals("sound that was sent although Mute was pressed (${audio().size} frames)", emptySet<Short>(), heard())
        say(FRESH)
        surface.press("Unmute")
        until("sound after unmuting") { audio().size > 20 }
        assertEquals(setOf(FRESH), heard())
    }

    private fun muteWhileOpening(surface: Surface) = ActivityScenario.launch(MainActivity::class.java).use {
        startWithHeldMicrophone()
        surface.press("Mute")
        val shown = reached(2000) { surface.shown() == "Unmute" }
        opening.countDown()
        until("HELLO") { laptop.hellos.size == 1 }
        Thread.sleep(800)
        assertTrue(
            "Mute was pressed first, but HELLO said muted=${laptop.hellos[0].muted}, and ${audio().size} frames with the samples ${heard()} arrived",
            laptop.hellos[0].muted && audio().isEmpty(),
        )
        assertTrue("the button did not change", shown)
        assertOnlyFreshSoundAfterUnmute(surface)
    }

    // ---------- Tests ----------

    @Test
    fun muteOnTheScreenWhileTheMicrophoneOpens() = muteWhileOpening(screen)

    @Test
    fun muteInTheNotificationWhileTheMicrophoneOpens() = muteWhileOpening(notification)

    @Test
    fun muteRightAfterStart() = ActivityScenario.launch(MainActivity::class.java).use {
        // Nothing is held back here. The two taps follow each other as fast as possible.
        MicService.start(context)
        screen.press("Mute")
        until("HELLO") { laptop.hellos.size == 1 }
        until("the muted state") { MicService.state.value is SessionState.Muted }
        Thread.sleep(200)                                  // frames that were already on their way
        val before = audio().size
        say(AFTER_MUTE)
        Thread.sleep(800)
        assertEquals("frames after the mute", before, audio().size)
        say(FRESH)
        screen.press("Unmute")
        until("sound after unmuting") { audio().size > before + 20 }
        assertFalse("${heard()}", AFTER_MUTE in heard())
    }

    @Test
    fun muteWhileTheLaptopAnswers() = ActivityScenario.launch(MainActivity::class.java).use {
        val answer = CountDownLatch(1)
        onHello = { answer.await(7, TimeUnit.SECONDS) }
        MicService.start(context)
        until("HELLO") { laptop.hellos.size == 1 }
        notification.press("Mute")
        until("the button to change") { notification.shown() == "Unmute" }
        answer.countDown()
        until("the muted state") { MicService.state.value is SessionState.Muted }
        assertOnlyFreshSoundAfterUnmute(notification)
    }

    @Test
    fun theLastOfManyQuickTapsCounts() = ActivityScenario.launch(MainActivity::class.java).use {
        for ((round, taps) in listOf(2, 3, 4, 5).withIndex()) {
            laptop.frames.clear()
            say(SECRET)
            startWithHeldMicrophone(round + 1)
            repeat(taps) { i ->
                val surface = if (i / 2 % 2 == 0) screen else notification
                surface.press(if (i % 2 == 0) "Mute" else "Unmute")
            }
            opening.countDown()
            until("HELLO in round $round") { laptop.hellos.size == round + 1 }
            val muted = taps % 2 == 1
            assertEquals("after $taps taps", muted, laptop.hellos.last().muted)
            Thread.sleep(500)
            assertEquals("after $taps taps", if (muted) emptySet<Short>() else setOf(SECRET), heard())
            MicService.stop(context)
            until("stop") { MicService.state.value is SessionState.Stopped }
        }
    }

    @Test
    fun muteTappedTwiceStaysMuted() = ActivityScenario.launch(MainActivity::class.java).use {
        startWithHeldMicrophone()
        val button = notification.button("Mute")
        button.send()
        button.send()                                      // the button on the screen has not changed yet
        until("the button to change", 3000) { notification.shown() == "Unmute" }
        opening.countDown()
        until("HELLO") { laptop.hellos.size == 1 }
        assertTrue("the second tap on Mute switched the microphone on", laptop.hellos[0].muted)
        assertOnlyFreshSoundAfterUnmute(notification)
    }

    @Test
    fun aMutedStartStaysMutedWhenTheConnectionFails() = ActivityScenario.launch(MainActivity::class.java).use {
        startWithHeldMicrophone()
        notification.press("Mute")
        reached(2000) { notification.shown() == "Unmute" }
        laptop.goOffline()
        opening.countDown()
        until("the failed attempt") { MicService.state.value is SessionState.Reconnecting }
        laptop.comeBack()
        until("HELLO") { laptop.hellos.size == 1 }
        Thread.sleep(300)
        laptop.cutConnection()
        until("the second HELLO", 15_000) { laptop.hellos.size == 2 }
        assertEquals("muted in every HELLO", listOf(true, true), laptop.hellos.map { it.muted })
        until("the muted state") { MicService.state.value is SessionState.Muted }
        assertOnlyFreshSoundAfterUnmute(notification)
    }

    @Test
    fun stopDuringAMutedStartSendsNothing() = ActivityScenario.launch(MainActivity::class.java).use {
        startWithHeldMicrophone()
        screen.press("Mute")
        reached(2000) { screen.shown() == "Unmute" }
        MicService.stop(context)
        until("stop") { MicService.state.value is SessionState.Stopped }
        opening.countDown()
        until("the late microphone to be released") { microphones[0].stopped }
        Thread.sleep(500)
        assertFalse("the microphone was started after Stop", microphones[0].started)
        assertTrue("connected after Stop", laptop.hellos.isEmpty())
        assertNull((MicService.state.value as SessionState.Stopped).error)

        // Mute belonged to the stopped start. The next one is an ordinary start.
        assertOrdinaryStart(count = 2)
    }

    @Test
    fun aStartAfterAMutedSessionIsUnmutedEverywhere() = ActivityScenario.launch(MainActivity::class.java).use {
        MicService.start(context)
        until("live") { MicService.state.value is SessionState.Live }
        screen.press("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        MicService.stop(context)
        until("stop") { MicService.state.value is SessionState.Stopped }
        laptop.frames.clear()
        laptop.hellos.clear()
        assertOrdinaryStart(count = 2)
    }

    /** Both buttons must tell the truth while the microphone opens, and all sound must arrive. */
    private fun assertOrdinaryStart(count: Int) {
        say(FRESH)
        startWithHeldMicrophone(count)
        until("a button on the screen") { screen.shown() != null }
        until("a button in the notification") { notification.shown() != null }
        Thread.sleep(500)
        assertEquals("the app's own mute value", false, MicService.muted.value)
        assertEquals("the buttons on the screen and in the notification", "Mute" to "Mute", screen.shown() to notification.shown())
        opening.countDown()
        until("live") { MicService.state.value is SessionState.Live }
        until("sound") { audio().size > 20 }
        assertFalse(laptop.hellos.single().muted)
        assertEquals(setOf(FRESH), heard())
    }

    @Test
    fun anOrdinaryStartSendsTheSound() {
        ActivityScenario.launch(MainActivity::class.java).use { assertOrdinaryStart(count = 1) }
    }

    @Test
    fun lateReportsOfTheOldMicrophoneChangeNothing() = ActivityScenario.launch(MainActivity::class.java).use {
        MicService.start(context)
        until("live") { MicService.state.value is SessionState.Live }
        MicService.stop(context)
        until("stop") { MicService.state.value is SessionState.Stopped }
        val old = microphones[0]
        old.say(SECRET)
        assertEquals("level after Stop", -100f, MicService.levelDb.value)

        laptop.frames.clear()
        startWithHeldMicrophone(count = 2)
        notification.press("Mute")
        until("the button to change", 3000) { notification.shown() == "Unmute" }
        old.say(SECRET)
        old.onSilenced(true)
        old.onFailed()
        Thread.sleep(300)
        assertEquals("level of the old microphone", -100f, MicService.levelDb.value)
        assertFalse("message of the old microphone", MicService.silenced.value)
        assertTrue("${MicService.state.value}", MicService.state.value is SessionState.Connecting)
        opening.countDown()
        until("the muted state") { MicService.state.value is SessionState.Muted }
        repeat(5) { old.say(SECRET) }
        assertOnlyFreshSoundAfterUnmute(notification)
    }

    @Test
    fun twoStartsNeverOpenTwoMicrophones() = ActivityScenario.launch(MainActivity::class.java).use {
        startWithHeldMicrophone()
        MicService.stop(context)
        until("stop") { MicService.state.value is SessionState.Stopped }
        val first = opening
        opening = CountDownLatch(0)
        say(FRESH)
        MicService.start(context)
        Thread.sleep(700)
        assertEquals("microphones open at the same time", 1, microphones.size)
        first.countDown()
        until("the first microphone to be released") { microphones[0].stopped }
        until("live") { MicService.state.value is SessionState.Live }
        until("sound") { audio().size > 20 }
        assertFalse(microphones[0].started)
        assertEquals(setOf(FRESH), heard())
    }

    private companion object {
        const val SECRET: Short = 12000
        const val AFTER_MUTE: Short = 9000
        const val FRESH: Short = 4000
        const val LONG_UNMUTE = "Muted. Tap to unmute"
    }
}
