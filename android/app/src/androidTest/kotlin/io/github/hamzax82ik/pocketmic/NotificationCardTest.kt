package io.github.hamzax82ik.pocketmic

import android.app.Notification
import android.app.NotificationManager
import io.github.hamzax82ik.pocketmic.core.SessionState
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notification on the real lock screen of Android, while the phone is locked with a PIN. */
class NotificationCardTest : LockedPhone() {
    /** Another app is open when the phone is locked, so only the notification is there. */
    private fun lockOutsideTheApp() {
        openApp()
        startSession()
        shell("input keyevent KEYCODE_HOME")
        until("the home screen") { !appIsOpen() }
        Thread.sleep(1000)
        lock()
        wake()
        waitFor("Mic is live")
    }

    private fun openCard() {
        waitFor("Expand")
        val card = find("Mic is live").place()
        // Other notifications have the same small arrow.
        tap(all("Expand").map { it.place() }.minBy { abs(it.centerY() - card.centerY()) })
        waitFor("Stop")
    }

    @Test
    fun theCardMutesAndStopsOnTheLockScreen() {
        lockOutsideTheApp()
        screenshot("card-closed")
        openCard()
        checkButtons("Mute", "Stop")
        waitFor("Sending to HP ZBook")
        screenshot("card-live")

        laptop.goOffline()
        waitFor("Reconnecting")
        screenshot("card-reconnecting")
        laptop.comeBack()
        until("live", 20) { MicService.state.value is SessionState.Live }
        waitFor("Mic is live")

        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        assertSilence()
        waitFor("No voice being sent. Mic still ready.")
        checkButtons("Unmute", "Stop")
        screenshot("card-muted")

        laptop.goOffline()
        waitFor("Reconnecting, still muted")
        waitFor("The mic may still be active")
        screenshot("card-reconnecting-muted")
        laptop.comeBack()
        until("the muted state", 20) { MicService.state.value is SessionState.Muted }
        assertTrue("muted in the second HELLO", laptop.hellos.last().muted)
        assertSilence()

        tap("Stop")
        assertStopped()
        until("the card to go") { !shows("Stop") }
        assertTrue("the phone was unlocked", keyguard.isKeyguardLocked)
    }

    @Test
    fun unmuteInTheCardNeedsThePin() {
        lockOutsideTheApp()
        openCard()
        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        checkUnmuteNeedsThePin()
    }

    @Test
    fun aLatePinInTheCardDoesNotUnmuteTheNextSession() {
        lockOutsideTheApp()
        openCard()
        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        checkALatePinDoesNotUnmuteTheNextSession()
    }

    @Test
    fun theCardHidesTheLaptopIfDetailsAreHidden() {
        showDetailsOnTheLockScreen(false)
        for (scale in listOf("1.0", "2.0")) {
            shell("settings put system font_scale $scale")
            Thread.sleep(1500)
            lockOutsideTheApp()
            assertLaptopIsNotNamed()
            checkButtons("Mute", "Stop")
            screenshot("card-private-text-$scale")
            tap("Mute")
            until("the muted state") { MicService.state.value is SessionState.Muted }
            assertSilence()
            waitFor("Muted")
            assertLaptopIsNotNamed()
            checkButtons("Unmute", "Stop")
            screenshot("card-private-muted-text-$scale")
            tap("Stop")
            assertStopped()
            assertTrue("the phone was unlocked", keyguard.isKeyguardLocked)
            unlockForTheNextRound()
        }
    }

    @Test
    fun unmuteInTheCardWithoutDetailsNeedsThePin() {
        showDetailsOnTheLockScreen(false)
        lockOutsideTheApp()
        tap("Mute")
        until("the muted state") { MicService.state.value is SessionState.Muted }
        checkUnmuteNeedsThePin()
    }

    @Test
    fun theCardIsCompleteWithLargeText() {
        for (scale in listOf("1.3", "2.0")) {
            shell("settings put system font_scale $scale")
            Thread.sleep(1500)
            lockOutsideTheApp()
            openCard()
            tap("Mute")
            until("the muted state") { MicService.state.value is SessionState.Muted }
            waitFor("Unmute")
            checkButtons("Unmute", "Stop")
            screenshot("card-text-$scale")
            laptop.goOffline()
            waitFor("Reconnecting, still muted")
            checkButtons("Unmute", "Stop")
            screenshot("card-text-$scale-reconnecting")
            laptop.comeBack()
            tap("Stop")
            assertStopped()
            unlockForTheNextRound()
        }
    }

    @Test
    fun theCardSaysWhenAnotherAppHasTheMicrophone() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun title() = notifications.activeNotifications.singleOrNull()?.notification?.extras?.getString(Notification.EXTRA_TITLE)
        openApp()
        startSession()
        until("the first text") { title() == "Mic is live" }
        microphone!!.onSilenced(true)
        until("the interruption") { title() == "Interrupted" }
        microphone!!.onSilenced(false)
        until("the end of the interruption") { title() == "Mic is live" }
        assertEquals(listOf("Mute", "Stop"), notifications.activeNotifications.single().notification.actions.map { it.title.toString() })
    }
}
