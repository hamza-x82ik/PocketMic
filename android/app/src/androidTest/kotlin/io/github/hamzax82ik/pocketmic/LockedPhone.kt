package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hamzax82ik.pocketmic.core.FakeReceiver
import io.github.hamzax82ik.pocketmic.core.MessageType
import io.github.hamzax82ik.pocketmic.core.Messages
import io.github.hamzax82ik.pocketmic.core.Ready
import io.github.hamzax82ik.pocketmic.core.SessionState
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule

/**
 * For tests that lock the phone with a PIN. They press with real taps at the place where a button is
 * drawn, and look at everything on the screen, also at the lock screen of Android itself.
 *
 * Only for an emulator: the PIN of the device is replaced. The build job runs these tests on their own.
 */
abstract class LockedPhone(notificationsAllowed: Boolean = true) {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO,
        *(if (notificationsAllowed && Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()),
    )

    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected val keyguard: KeyguardManager = context.getSystemService(KeyguardManager::class.java)
    protected val power: PowerManager = context.getSystemService(PowerManager::class.java)
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val store = PairingStore(context)
    protected val laptop = FakeReceiver(LaptopIdentity.tls) {
        Messages.encode(MessageType.READY, Ready.serializer(), Ready(1, "HP ZBook", "pcm16", it.sampleRate, 1, 10, null))
    }
    @Volatile protected var microphone: PretendMicrophone? = null

    /** Delivers the same number again and again. Nobody is recorded. */
    protected class PretendMicrophone : Microphone {
        @Volatile private var stopped = false
        lateinit var onSilenced: (Boolean) -> Unit
        override val sampleRate = 48000
        override fun start(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit, onFailed: () -> Unit) {
            this.onSilenced = onSilenced
            thread(name = "test-microphone", isDaemon = true) {
                while (!stopped) { onFrame(ShortArray(480) { 4000 }); Thread.sleep(10) }
            }
        }
        override fun stop() { stopped = true }
        override fun awaitReleased(ms: Long) = true
    }

    @Before
    fun setPin() {
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        shell("settings put global stay_on_while_plugged_in 0")
        shell("settings put system screen_off_timeout 60000")
        unlockWithoutPin()
        shell("settings put secure lock_screen_show_notifications 1")
        showDetailsOnTheLockScreen(true)
        shell("locksettings set-pin $PIN")
        until("the PIN") { keyguard.isDeviceSecure }
        assertTrue(store.save(PairedLaptop("HP ZBook", listOf("127.0.0.1"), laptop.port, LaptopIdentity.fingerprint, "secret", null)))
        MicService.openMicrophone = { _, _ -> PretendMicrophone().also { microphone = it } }
    }

    @After
    fun removePin() {
        MicService.stop(context)
        shell("locksettings clear --old $PIN")
        unlockWithoutPin()
        shell("input keyevent KEYCODE_HOME")
        shell("settings put system font_scale 1.0")
        shell("settings put system user_rotation 0")
        MicService.openMicrophone = { rates, noiseSuppression -> AudioCapture.open(rates, noiseSuppression) }
        laptop.close()
        store.forget()
    }

    /**
     * Turns the screen off and on first. That closes a question for the PIN that a test has left open.
     * It also starts the time again after which the screen turns off by itself.
     */
    private fun unlockWithoutPin() {
        shell("input keyevent KEYCODE_SLEEP")
        until("the screen to go off") { !power.isInteractive }
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        until("the unlocked phone") { !keyguard.isKeyguardLocked }
    }

    protected fun unlockForTheNextRound() {
        shell("locksettings clear --old $PIN")
        unlockWithoutPin()
        shell("locksettings set-pin $PIN")
        until("the PIN") { keyguard.isDeviceSecure }
    }

    // ---------- The phone ----------

    protected fun shell(command: String): String {
        val output = automation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    protected fun openApp() {
        shell("am start -W -n ${context.packageName}/${MainActivity::class.java.name}")
        until("the app") { appIsOpen() }
    }

    /** One of our own screens is visible. The notification does not count: it belongs to Android's window. */
    protected fun appIsOpen() = automation.windows.any { it.root?.packageName == context.packageName }

    protected fun startSession() {
        MicService.start(context)
        until("live") { MicService.state.value is SessionState.Live }
        until("sound") { audioFrames() > 20 }
    }

    /** Android's own setting: show the contents of notifications on the lock screen, or hide them. */
    protected fun showDetailsOnTheLockScreen(show: Boolean) {
        shell("settings put secure lock_screen_allow_private_notifications ${if (show) 1 else 0}")
    }

    protected fun enterPin(pin: String) {
        shell("input text $pin")
        shell("input keyevent KEYCODE_ENTER")
    }

    protected fun assertLaptopIsNotNamed() {
        val found = visible().filter { "ZBook" in it.text?.toString().orEmpty() + it.contentDescription?.toString().orEmpty() }
        assertTrue("the laptop's name is on the screen: ${found.map { it.words() }}", found.isEmpty())
    }

    /**
     * Taps Unmute on the locked phone. Without the right PIN the microphone must stay muted. With it,
     * the phone is unlocked and the sound comes back.
     */
    protected fun checkUnmuteNeedsThePin() {
        val place = find("Unmute").place()
        tap(place)
        try {
            until("Android's question for the PIN") { asksForPin() }
        } catch (e: AssertionError) {
            // Still a failure. A second tap only tells whether the first one came at a bad moment.
            val now = all("Unmute").map { it.place() }
            now.firstOrNull()?.let(::tap)
            Thread.sleep(3000)
            throw AssertionError("Tapped at $place, Unmute is now at $now. A second tap ${if (asksForPin()) "works" else "does not work either"}.", e)
        }
        Thread.sleep(1000)
        assertStillMuted("without a PIN")
        enterPin("9999")
        Thread.sleep(1500)
        assertStillMuted("with a wrong PIN")
        MicService.setMuted(context, false)                // the command itself, without any button
        Thread.sleep(500)
        assertStillMuted("by the command")

        enterPin(PIN)
        until("the unlocked phone") { !keyguard.isKeyguardLocked }
        until("live") { MicService.state.value is SessionState.Live }
        assertSound()
    }

    /**
     * Taps Unmute, and before the PIN is entered, the session ends and a new muted one begins. The PIN
     * then unlocks the phone, but it was not meant for the new session.
     */
    protected fun checkALatePinDoesNotUnmuteTheNextSession() {
        tap("Unmute")
        until("Android's question for the PIN") { asksForPin() }
        val old = MicService.session
        MicService.stop(context)
        until("stop") { MicService.state.value is SessionState.Stopped }
        MicService.start(context)
        MicService.setMuted(context, true)
        until("the new muted session") { MicService.session != old && MicService.state.value is SessionState.Muted }
        val before = audioFrames()
        if (!asksForPin()) shell("wm dismiss-keyguard")    // Android may close the question with our page
        until("the question again") { asksForPin() }
        enterPin(PIN)
        until("the unlocked phone") { !keyguard.isKeyguardLocked }
        Thread.sleep(4000)                                 // longer than UnmuteActivity ever waits
        assertTrue("the old PIN unmuted the new session", MicService.muted.value && MicService.state.value is SessionState.Muted)
        assertEquals("sound of the new session", before, audioFrames())
        MicService.setMuted(context, false)
        until("live") { MicService.state.value is SessionState.Live }
        assertSound()
    }

    /** Only the page for the PIN has a button for emergency calls. Our card can still be behind it. */
    private fun asksForPin() = shows("Emergency")

    private fun assertStillMuted(how: String) {
        assertTrue("the phone was unlocked $how", keyguard.isDeviceLocked)
        assertTrue("unmuted $how", MicService.muted.value && MicService.state.value is SessionState.Muted)
        assertSilence()
    }

    protected fun lock() {
        shell("input keyevent KEYCODE_SLEEP")
        until("the screen to go off") { !power.isInteractive }
        until("the lock") { keyguard.isKeyguardLocked }
        Thread.sleep(1500)
    }

    protected fun wake() {
        shell("input keyevent KEYCODE_WAKEUP")
        until("the screen to go on") { power.isInteractive }
        Thread.sleep(1000)
    }

    /** For people to look at. The build job collects the files. */
    protected fun screenshot(name: String) {
        Thread.sleep(700)                                  // animations of Android
        shell("screencap -p /data/local/tmp/pocketmic-$name.png")
    }

    // ---------- The screen ----------

    /** Everything that is visible now, in all windows. */
    protected fun visible(): List<AccessibilityNodeInfo> {
        val found = mutableListOf<AccessibilityNodeInfo>()
        val waiting = ArrayDeque(automation.windows.mapNotNull { it.root }.filter { it.refresh() })
        while (waiting.isNotEmpty()) {
            val node = waiting.removeFirst()
            if (node.isVisibleToUser) found += node
            waiting += node.children()
        }
        return found
    }

    /** As they are now. Without refresh(), Android may hand out an old copy. */
    protected fun AccessibilityNodeInfo.children() = (0 until childCount).mapNotNull(::getChild).filter { it.refresh() }

    protected fun AccessibilityNodeInfo.words() = (text ?: contentDescription)?.toString().orEmpty().trim()

    /** The part that reacts to a finger. In our own screens the word is only something inside of it. */
    protected fun AccessibilityNodeInfo.button(): AccessibilityNodeInfo? {
        var node: AccessibilityNodeInfo? = this
        while (node?.isClickable == false) node = node.parent
        return node
    }

    protected fun AccessibilityNodeInfo.place() = Rect().also(::getBoundsInScreen)
    protected fun all(words: String) = visible().filter { it.words() == words }
    protected fun shows(words: String) = all(words).isNotEmpty()
    protected fun waitFor(words: String) { find(words) }

    /** Waits for the words and returns what was found. A second look could come while the screen is redrawn. */
    protected fun find(words: String): AccessibilityNodeInfo {
        var found: AccessibilityNodeInfo? = null
        until("\"$words\" on the screen") { found = all(words).firstOrNull(); found != null }
        return found!!
    }

    protected fun tap(words: String) = tap(find(words).place())

    protected fun tap(place: Rect) { shell("input tap ${place.centerX()} ${place.centerY()}") }

    /** The buttons of a card must be there once, large enough for a finger and fully on the screen. */
    protected fun checkButtons(vararg names: String) {
        val metrics = context.resources.displayMetrics
        for (name in names) {
            val place = all(name).let { assertEquals("buttons called $name", 1, it.size); it[0].button()!!.place() }
            assertTrue("$name is only ${place.width()} x ${place.height()} pixels", minOf(place.width(), place.height()) >= 47.5f * metrics.density)
            assertTrue("$name leaves the screen: $place", place.left >= 0 && place.right <= metrics.widthPixels)
        }
    }

    // ---------- What really arrives at the laptop ----------

    protected fun audioFrames() = laptop.frames.count { it.type == MessageType.AUDIO }

    protected fun assertSilence() {
        Thread.sleep(300)                                  // frames that were already on their way
        val before = audioFrames()
        Thread.sleep(700)
        assertEquals("frames while no sound may be sent", before, audioFrames())
    }

    protected fun assertSound() {
        val before = audioFrames()
        until("sound") { audioFrames() > before + 20 }
    }

    protected fun assertStopped() {
        until("stop") { MicService.state.value is SessionState.Stopped }
        assertEquals(null, (MicService.state.value as SessionState.Stopped).error)
        assertSilence()
    }

    protected fun until(what: String, seconds: Long = 10, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (!condition()) {
            if (System.nanoTime() > end) {
                shell("screencap -p /data/local/tmp/pocketmic-failed.png")
                throw AssertionError("Timed out: $what. State: ${MicService.state.value}. On the screen: ${visible().map { it.words() }.filter { it.isNotEmpty() }}\n${whatAndroidDid()}")
            }
            Thread.sleep(50)
        }
    }

    /** The last times that Android started or paused a page, or switched the screen. For failed tests. */
    private fun whatAndroidDid() = shell("logcat -b events -d -v time").lines()
        .filter { line -> listOf("wm_pause", "wm_on_paused", "wm_on_resume", "wm_create", "wm_new_intent", "screen_toggled", "power_screen_state").any { it in line } }
        .takeLast(40).joinToString("\n")

    protected companion object { const val PIN = "1234" }
}
