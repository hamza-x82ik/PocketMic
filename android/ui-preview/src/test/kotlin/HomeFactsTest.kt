import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.Buttons
import io.github.hamzax82ik.pocketmic.ui.HomeFacts
import io.github.hamzax82ik.pocketmic.ui.NodeLook
import io.github.hamzax82ik.pocketmic.ui.Tone
import io.github.hamzax82ik.pocketmic.ui.homeFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the main screen tells the user about the microphone. */
class HomeFactsTest {
    private val sessionStates = listOf(
        SessionState.Connecting, SessionState.Live("HP"), SessionState.Muted("HP"), SessionState.Reconnecting("timeout"),
    )

    private fun facts(state: SessionState, muted: Boolean = false, silenced: Boolean = false, on: Boolean = true, released: Boolean = true) =
        homeFacts(state, muted, silenced, on, released, "HP", bluetooth = false, gainDb = 0, warning = null, canStart = true)

    private fun HomeFacts.text() = "$word $sentence ${stations.joinToString { it.state }}"

    @Test
    fun muteIsOfferedFromTheFirstMomentAfterStart() {
        assertEquals(Buttons.Mute, facts(SessionState.Connecting, on = false).buttons)
    }

    @Test
    fun aMuteStaysVisibleInEverySessionState() {
        for (state in sessionStates) for (silenced in listOf(false, true)) for (on in listOf(false, true)) {
            val shown = facts(state, muted = true, silenced = silenced, on = on)
            assertEquals("$state", Buttons.Unmute, shown.buttons)
            assertTrue("$state", shown.crossedOut)
            assertFalse("$state", shown.metering)
            assertFalse("$state", shown.stations.any { it.look == NodeLook.Flowing || it.soundArrives })
            assertTrue("$state", shown.stillMuted || shown.word == "Muted")
        }
    }

    @Test
    fun onlyLiveLooksLive() {
        for (state in sessionStates + SessionState.Stopped(null) + SessionState.Stopped("x", "gave_up")) {
            val shown = facts(state)
            assertEquals("$state", state is SessionState.Live, shown.tone == Tone.Live)
            assertEquals("$state", state is SessionState.Live, shown.metering)
        }
        assertFalse(facts(SessionState.Live("HP"), silenced = true).metering)
    }

    @Test
    fun theMicrophoneIsOnlyCalledOffAfterItWasReleased() {
        val ends = listOf(null, "gave_up", "stopped_by_laptop", "auth_failed").map { SessionState.Stopped(it?.let { "text" }, it) }
        for (end in ends) {
            assertFalse("$end", Regex("\\boff\\b", RegexOption.IGNORE_CASE).containsMatchIn(facts(end, released = false).text()))
            assertTrue("$end", Regex("\\boff\\b", RegexOption.IGNORE_CASE).containsMatchIn(facts(end, released = true).text()))
        }
    }

    @Test
    fun aMicrophoneThatAndroidKeepsIsNeverCalledOff() {
        val stuck = facts(SessionState.Stopped("Android has not released the microphone yet."), released = true)
        assertEquals("May be on", stuck.stations.first().state)
        assertEquals(Tone.Attention, stuck.tone)
        assertFalse(" off" in stuck.text().lowercase())
    }

    @Test
    fun reconnectingDoesNotPromiseThatTheMicrophoneIsOff() {
        assertTrue("may still be active" in facts(SessionState.Reconnecting("timeout")).sentence)
    }
}
