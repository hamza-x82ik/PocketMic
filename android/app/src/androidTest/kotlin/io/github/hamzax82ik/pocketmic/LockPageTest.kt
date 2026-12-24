package io.github.hamzax82ik.pocketmic

import android.view.accessibility.AccessibilityNodeInfo
import io.github.hamzax82ik.pocketmic.core.SessionState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Duovaaz's own page on the lock screen, while the phone is locked with a PIN. */
class LockPageTest : LockedPhone() {
    private fun lockInsideTheApp() {
        openApp()
        startSession()
        lock()
        wake()
        waitFor("Unlock")
    }

    /** Everything a finger could press in our own window, by the words inside. */
    private fun buttons() = visible().filter { it.packageName == context.packageName && it.isClickable }.map(::wordsInside).toSet()

    private fun wordsInside(node: AccessibilityNodeInfo): String =
        node.words() + node.children().joinToString("") { wordsInside(it) }

    private fun assertLockedWithoutThePage() {
        until("the page to go") { !appIsOpen() }
        assertTrue("the phone was unlocked", keyguard.isKeyguardLocked)
    }

    @Test
    fun thePageMutesAndStops() {
        lockInsideTheApp()
        assertTrue(keyguard.isKeyguardLocked)
        waitFor("Mic is live")
        waitFor("Sending to HP ZBook")
        assertTrue("the real date", shows(SimpleDateFormat("EEEE, MMMM d", Locale.US).format(Date())))
        checkButtons("Mute", "Stop", "Unlock")
        assertEquals("all that can be pressed", setOf("Mute", "Stop", "Unlock"), buttons())
        screenshot("page-live")

        laptop.goOffline()
        waitFor("Reconnecting")
        screenshot("page-reconnecting")
        laptop.comeBack()
        until("live", 20) { MicService.state.value is SessionState.Live }
        waitFor("Mic is live")

        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        assertSilence()
        waitFor("No voice being sent. Mic still ready.")
        assertEquals("all that can be pressed", setOf("Unmute", "Stop", "Unlock"), buttons())
        screenshot("page-muted")

        laptop.goOffline()
        waitFor("Reconnecting, still muted")
        screenshot("page-reconnecting-muted")
        laptop.comeBack()
        until("the muted state", 20) { MicService.state.value is SessionState.Muted }
        assertTrue("muted in the second HELLO", laptop.hellos.last().muted)
        assertSilence()

        tap("Stop")
        assertStopped()
        assertLockedWithoutThePage()
    }

    @Test
    fun unmuteOnThePageNeedsThePin() {
        lockInsideTheApp()
        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        checkUnmuteNeedsThePin()
        waitFor("Sensitivity")
        assertFalse("the page is still there", shows("Unlock"))
    }

    @Test
    fun aLatePinOnThePageDoesNotUnmuteTheNextSession() {
        lockInsideTheApp()
        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        checkALatePinDoesNotUnmuteTheNextSession()
    }

    @Test
    fun thePageHidesTheLaptopIfDetailsAreHidden() {
        showDetailsOnTheLockScreen(false)
        lockInsideTheApp()
        waitFor("Sending to your laptop")
        assertLaptopIsNotNamed()
        checkButtons("Mute", "Stop", "Unlock")
        screenshot("page-private")
        // Changing the setting counts the next time the page appears.
        showDetailsOnTheLockScreen(true)
        lock()
        wake()
        waitFor("Sending to HP ZBook")
    }

    @Test
    fun muteAndStopStayReachableWhenThePhoneIsTurned() {
        lockInsideTheApp()
        shell("settings put system accelerometer_rotation 0")
        shell("settings put system user_rotation 1")
        until("the turned screen") { context.resources.displayMetrics.let { it.widthPixels > it.heightPixels } }
        Thread.sleep(1500)                                 // Android draws the page again
        checkButtons("Mute", "Stop")
        screenshot("page-turned")
        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        assertSilence()
        waitFor("Unmute")
        tap("Stop")
        assertStopped()
        assertLockedWithoutThePage()
    }

    @Test
    fun unlockAsksForThePin() {
        lockInsideTheApp()
        tap("Unlock")
        until("Android's question") { !shows("Mic is live") }
        Thread.sleep(1000)
        assertTrue("unlocked without a PIN", keyguard.isKeyguardLocked)
        enterPin("9999")
        Thread.sleep(1500)
        assertTrue("unlocked with a wrong PIN", keyguard.isKeyguardLocked)
        assertFalse("the app is open on a locked phone", shows("Sensitivity"))

        enterPin(PIN)
        until("the unlocked phone") { !keyguard.isKeyguardLocked }
        waitFor("Sensitivity")
        assertFalse("the page is still there", shows("Unlock"))
        assertTrue("the session must go on", MicService.state.value is SessionState.Live)
        assertSound()
    }

    @Test
    fun goingBackLeadsToTheNormalLockScreen() {
        lockInsideTheApp()
        shell("input keyevent KEYCODE_BACK")
        assertLockedWithoutThePage()
        // The notification still has everything.
        waitFor("Mic is live")
        assertTrue(MicService.state.value is SessionState.Live)
    }

    @Test
    fun thePageClosesWhenTheSessionEndsWithTheScreenOff() {
        openApp()
        startSession()
        lock()
        MicService.stop(context)
        assertStopped()
        wake()
        assertLockedWithoutThePage()
    }

    @Test
    fun noPageWithoutASession() {
        openApp()
        lock()
        wake()
        assertLockedWithoutThePage()
    }

    @Test
    fun noPageIfAnotherAppWasOpen() {
        openApp()
        startSession()
        shell("input keyevent KEYCODE_HOME")
        until("the home screen") { !appIsOpen() }
        lock()
        wake()
        assertLockedWithoutThePage()
        waitFor("Mic is live")                             // the notification
    }

    /** Home and the power button directly after each other. The app hears about both almost at once. */
    @Test
    fun noPageIfThePhoneIsLockedRightAfterLeaving() {
        openApp()
        startSession()
        repeat(6) {
            shell("input keyevent KEYCODE_HOME KEYCODE_SLEEP")
            until("the screen to go off") { !power.isInteractive }
            until("the lock") { keyguard.isKeyguardLocked }
            Thread.sleep(1500)
            wake()
            assertLockedWithoutThePage()
            unlockForTheNextRound()
            openApp()
        }
    }

    @Test
    fun thePageLetsTheScreenTurnOff() {
        lockInsideTheApp()
        shell("settings put system screen_off_timeout 10000")
        shell("input tap 540 1500")                        // an empty place, starts the time again
        until("the screen to go off by itself", 40) { !power.isInteractive }
        assertTrue("the microphone goes on", MicService.state.value is SessionState.Live)
        wake()
        waitFor("Mic is live")
        checkButtons("Mute", "Stop", "Unlock")
    }

    @Test
    fun everythingFitsWithLargeText() {
        for (scale in listOf("1.3", "2.0")) {
            shell("settings put system font_scale $scale")
            Thread.sleep(1500)
            lockInsideTheApp()
            tap("Mute")
            waitFor("Unmute")
            checkButtons("Unmute", "Stop", "Unlock")
            screenshot("page-text-$scale")
            tap("Stop")
            assertStopped()
            assertLockedWithoutThePage()
            unlockForTheNextRound()
        }
    }
}
