import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.sessionCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the notification and the lock-screen page tell the user about the microphone. */
class SessionCardTest {
    private val live = SessionState.Live("HP ZBook")
    private val lost = SessionState.Reconnecting("timeout")

    private fun words(state: SessionState, muted: Boolean = false, silenced: Boolean = false) =
        sessionCard(state, muted, silenced, "HP ZBook").let { it.title to it.text }

    @Test
    fun theWordsAreThoseOfThePrototype() {
        assertEquals("Mic is live" to "Sending to HP ZBook", words(live))
        assertEquals("Muted" to "No voice being sent. Mic still ready.", words(SessionState.Muted("HP ZBook"), muted = true))
        assertEquals("Reconnecting" to "The mic may still be active", words(lost))
        assertEquals("Reconnecting, still muted" to "The mic may still be active", words(lost, muted = true))
        assertEquals("Interrupted" to "Another app is using the mic", words(live, silenced = true))
        assertEquals("Connecting" to "HP ZBook", words(SessionState.Connecting))
    }

    @Test
    fun itNeverSaysLiveAfterMuteOrWhileAnotherAppHasTheMicrophone() {
        // Mute was pressed, but the session has not reported it yet.
        assertEquals("Muted", words(live, muted = true).first)
        // Unmute was pressed, but the session is still muted.
        assertEquals("Muted", words(SessionState.Muted("HP ZBook"), muted = false).first)
        for (muted in listOf(false, true)) assertEquals("Interrupted", words(live, muted, silenced = true).first)
    }

    @Test
    fun theLaptopIsNeverNamedIfDetailsAreHidden() {
        for (state in listOf(SessionState.Connecting, live, SessionState.Muted("HP ZBook"), lost)) for (muted in listOf(false, true)) {
            val card = sessionCard(state, muted, false, "HP ZBook", hideLaptop = true)
            assertFalse("$card", "HP" in card.title + card.text)
        }
        assertEquals("Sending to your laptop", sessionCard(live, false, false, "HP ZBook", hideLaptop = true).text)
    }

    @Test
    fun theButtonFollowsWhatTheUserWants() {
        for (state in listOf(SessionState.Connecting, live, SessionState.Muted("HP ZBook"), lost)) for (muted in listOf(false, true)) {
            assertEquals(muted, sessionCard(state, muted, false, "HP ZBook").muted)
        }
        assertTrue(sessionCard(live, true, silenced = true, "HP ZBook").muted)
    }
}
