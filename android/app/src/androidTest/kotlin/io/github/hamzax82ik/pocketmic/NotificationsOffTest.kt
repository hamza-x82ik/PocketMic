package io.github.hamzax82ik.pocketmic

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hamzax82ik.pocketmic.core.SessionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user said no to notifications. The microphone must still work, the app must
 * explain what is missing, and Stop must be reachable inside the app. The build job
 * takes the permission away before it starts this test.
 */
class NotificationsOffTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation

    /** The part of the screen with this text. Reads the screen like a screen reader does. */
    private fun find(what: String, matches: (String) -> Boolean): AccessibilityNodeInfo {
        val end = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < end) {
            val waiting = ArrayDeque(listOfNotNull(automation.rootInActiveWindow))
            while (waiting.isNotEmpty()) {
                val node = waiting.removeFirst()
                if (matches(node.text?.toString().orEmpty())) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let { waiting += it }
            }
            Thread.sleep(100)
        }
        throw AssertionError("Not on the screen: $what. State: ${MicService.state.value}")
    }

    @Test
    fun theAppExplainsTheMissingControlsAndStopWorksInTheApp() {
        assertFalse("this test needs notifications to be denied", MicService.canShowControls(context))
        val store = PairingStore(context)
        // Nobody listens on this port. The session keeps trying, which is enough to test Stop.
        assertTrue(store.save(PairedLaptop("Test", listOf("127.0.0.1"), 9, ByteArray(32) { 1 }, "secret", null)))
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                MicService.start(context)
                find("the explanation") { it.startsWith("Notifications are off") && it.contains("lock screen") }
                val command = automation.executeShellCommand("screencap -p /data/local/tmp/pocketmic-notifications-off.png")
                ParcelFileDescriptor.AutoCloseInputStream(command).use { stream -> while (stream.read() >= 0) Unit }
                assertTrue("${MicService.state.value}", MicService.state.value !is SessionState.Stopped)

                var button: AccessibilityNodeInfo? = find("Stop") { it == "Stop" }
                while (button != null && !button.isClickable) button = button.parent
                assertTrue("Stop is not a button", button!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                val end = System.nanoTime() + 5_000_000_000
                while (MicService.state.value !is SessionState.Stopped && System.nanoTime() < end) Thread.sleep(20)
                assertNull((MicService.state.value as SessionState.Stopped).error)
            }
        } finally {
            store.forget()
        }
    }
}
