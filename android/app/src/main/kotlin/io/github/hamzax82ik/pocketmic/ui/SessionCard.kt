package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.runtime.Immutable
import io.github.hamzax82ik.pocketmic.core.SessionState

/** What the notification and the lock-screen page say. Both show the same two lines and the same two buttons. */
@Immutable
data class SessionCard(
    val title: String,
    val text: String,
    /** What the user wants. It decides between the buttons Mute and Unmute, and between the two icons. */
    val muted: Boolean,
)

/**
 * @param laptop the name of the paired laptop, or empty as long as it is not known.
 * @param hideLaptop for a locked phone whose owner does not want details on the lock screen.
 */
fun sessionCard(state: SessionState, muted: Boolean, silenced: Boolean, laptop: String, hideLaptop: Boolean = false): SessionCard {
    val (title, text) = when (state) {
        is SessionState.Live, is SessionState.Muted -> when {
            silenced -> "Interrupted" to "Another app is using the mic"
            muted || state is SessionState.Muted -> "Muted" to "No voice being sent. Mic still ready."
            else -> "Mic is live" to "Sending to ${if (hideLaptop) "your laptop" else (state as SessionState.Live).receiverName}"
        }
        is SessionState.Reconnecting -> (if (muted) "Reconnecting, still muted" else "Reconnecting") to "The mic may still be active"
        // After Stop there is no card anymore.
        is SessionState.Connecting, is SessionState.Stopped -> "Connecting" to if (hideLaptop) "" else laptop
    }
    return SessionCard(title, text, muted)
}
