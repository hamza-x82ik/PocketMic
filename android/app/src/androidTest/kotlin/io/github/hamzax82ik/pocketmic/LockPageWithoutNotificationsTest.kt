package io.github.hamzax82ik.pocketmic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The user has said no to notifications. The build job arranges that before it starts this test. */
class LockPageWithoutNotificationsTest : LockedPhone(notificationsAllowed = false) {
    @Test
    fun thePageStillMutesAndStops() {
        assertFalse("this test needs notifications to be denied", MicService.canShowControls(context))
        openApp()
        startSession()
        waitFor("Notifications are off. The lock screen has Mute and Stop only if PocketMic is open when you lock the phone.")
        lock()
        wake()
        waitFor("Mic is live")
        checkButtons("Mute", "Stop", "Unlock")
        tap("Mute")
        waitFor("Muted")
        assertSilence()
        tap("Stop")
        assertStopped()
        assertTrue("the phone was unlocked", keyguard.isKeyguardLocked)
    }
}
