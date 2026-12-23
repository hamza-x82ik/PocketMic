package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.hamzax82ik.pocketmic.core.SessionState

/*
 * What the main screen says. The screen itself (HomeScreen.kt) only draws these values.
 * homeFacts() turns the real state of the service into them. It is the only place that decides
 * what the user is told, so it can be tested without a phone.
 */

/** The colour of the status field. */
enum class Tone { Idle, Live, Muted, Attention }

/** One stop on the way from the phone to the laptop. */
@Immutable
data class Station(val icon: ImageVector, val look: NodeLook, val name: String, val state: String, val soundArrives: Boolean = false)

enum class WarningKind { WhatToCheck, MicrophoneOff, NoLaptop, NotificationsOff }

/** Shown as a small chip. Its panel holds [text] and one button. */
@Immutable
data class Warning(
    val kind: WarningKind, val icon: ImageVector, val title: String, val text: String, val action: String,
    /** What a screen reader says for the chip. */
    val spoken: String = title,
)

enum class Buttons { Start, TryAgain, PairAgain, Mute, Unmute, Busy }

@Immutable
data class HomeFacts(
    val tone: Tone,
    val word: String,
    val sentence: String,
    val stations: List<Station>,
    val buttons: Buttons,
    val bluetooth: Boolean = false,
    val gainDb: Int = 0,
    val crossedOut: Boolean = false,
    /** Only true while sound really goes to the laptop. */
    val metering: Boolean = false,
    val stillMuted: Boolean = false,
    val warning: Warning? = null,
    /** False if Android refuses the microphone without asking again. */
    val canStart: Boolean = true,
    /** A short line below the sentence. */
    val note: String? = null,
)

/**
 * @param microphoneOn the service has opened the microphone.
 * @param microphoneReleased enough time has passed since the end of the last session. If Android had
 *   not given the microphone back, the service would have reported it by now. Until then the screen
 *   does not claim that the microphone is off.
 */
fun homeFacts(
    state: SessionState, muted: Boolean, silenced: Boolean, microphoneOn: Boolean, microphoneReleased: Boolean,
    laptop: String, bluetooth: Boolean, gainDb: Int, warning: Warning?, canStart: Boolean,
): HomeFacts {
    val isMuted = muted || state is SessionState.Muted
    val sessionButtons = if (isMuted) Buttons.Unmute else Buttons.Mute
    val phoneNode = if (isMuted) NodeLook.Muted else NodeLook.Ready
    val phoneState = if (isMuted) "Muted" else if (microphoneOn) "On" else "Starting"

    fun facts(
        tone: Tone, word: String, sentence: String, buttons: Buttons,
        phone: Pair<NodeLook, String>, link: Pair<NodeLook, String>, receiver: Pair<NodeLook, String>,
        flowing: Int = 0, stillMuted: Boolean = false, chip: Warning? = warning,
    ) = HomeFacts(
        tone, word, sentence, stations(laptop, bluetooth, isMuted, phone, link, receiver, flowing), buttons, bluetooth, gainDb,
        crossedOut = isMuted, metering = tone == Tone.Live, stillMuted = stillMuted, warning = chip, canStart = canStart,
    )

    return when (state) {
        is SessionState.Connecting -> facts(
            Tone.Idle, "Connecting", if (microphoneOn) "The mic is on. $laptop isn\u2019t receiving yet." else "Looking for $laptop.", sessionButtons,
            (if (isMuted || microphoneOn) phoneNode else NodeLook.Off) to phoneState, NodeLook.Off to "Trying", NodeLook.Off to "Not receiving",
            flowing = if (microphoneOn && !isMuted) 1 else 0, stillMuted = isMuted,
        )
        is SessionState.Live, is SessionState.Muted -> when {
            silenced -> facts(
                Tone.Attention, "Interrupted", "Another app is using the mic. It returns when that app lets go.", sessionButtons,
                NodeLook.Problem to "Busy", NodeLook.Ready to "Connected", NodeLook.Off to "No voice sent", stillMuted = isMuted,
            )
            isMuted -> facts(
                Tone.Muted, "Muted", "No voice being sent. The mic stays ready until you tap Stop.", sessionButtons,
                NodeLook.Muted to "Muted", NodeLook.Ready to "Connected", NodeLook.Off to "No voice sent",
            )
            else -> facts(
                Tone.Live, "Live", "Your voice is going to $laptop.", sessionButtons,
                NodeLook.Flowing to "On", NodeLook.Flowing to "Connected", NodeLook.Flowing to "Receiving", flowing = 2,
            )
        }
        is SessionState.Reconnecting -> facts(
            Tone.Attention, "Reconnecting", "$laptop can\u2019t be reached. The mic may still be active.", sessionButtons,
            phoneNode to phoneState, NodeLook.Problem to "Lost", NodeLook.Off to "Not receiving", stillMuted = isMuted,
        )
        is SessionState.Stopped -> stopped(state, microphoneReleased, laptop, bluetooth, gainDb, warning, canStart)
    }
}

private fun stopped(
    state: SessionState.Stopped, released: Boolean, laptop: String, bluetooth: Boolean, gainDb: Int, warning: Warning?, canStart: Boolean,
): HomeFacts {
    val error = state.error
    // The service has no code for this one yet. See BACKEND_REQUIREMENTS.md, number 5.
    val notReleased = error != null && "not released the microphone" in error
    val phone = NodeLook.Off to if (notReleased) "May be on" else if (released) "Off" else "Stopping"
    val off = if (released) " The mic is off." else ""
    val path = stations(laptop, bluetooth, false, phone, NodeLook.Off to "Not in use", NodeLook.Off to "Remembered", 0)
    fun ended(sentence: String, buttons: Buttons = Buttons.TryAgain, tone: Tone = Tone.Idle, chip: Warning? = warning) =
        HomeFacts(tone, "Stopped", sentence, path, buttons, bluetooth, gainDb, warning = chip, canStart = canStart)

    return when {
        error == null -> HomeFacts(
            Tone.Idle, "Ready", (if (released) "Mic off. " else "") + "Tap Start to send your voice to $laptop.",
            path, Buttons.Start, bluetooth, gainDb, warning = warning, canStart = canStart,
        )
        notReleased -> ended(error, tone = Tone.Attention)
        state.code == "gave_up" -> ended("$laptop was out of reach for 60 seconds.$off", chip = whatToCheck(bluetooth))
        state.code == "stopped_by_laptop" -> ended("$laptop ended the session.$off")
        state.code == "auth_failed" -> ended("$laptop no longer knows this phone.$off Pair again to use it.", Buttons.PairAgain)
        else -> ended(error)
    }
}

/** [flowing]: 0 = no sound on the way, 1 = up to the connection, 2 = up to the laptop. */
fun stations(
    laptop: String, bluetooth: Boolean, muted: Boolean,
    phone: Pair<NodeLook, String>, link: Pair<NodeLook, String>, receiver: Pair<NodeLook, String>, flowing: Int,
) = listOf(
    Station(if (muted) MicIcons.MicOff else MicIcons.Mic, phone.first, "Phone mic", phone.second),
    Station(if (bluetooth) MicIcons.Bluetooth else MicIcons.Wifi, link.first, if (bluetooth) "Bluetooth" else "Wi-Fi", link.second, flowing >= 1),
    Station(MicIcons.Laptop, receiver.first, laptop, receiver.second, flowing >= 2),
)

// ---------- Warnings ----------

fun whatToCheck(bluetooth: Boolean) = Warning(
    WarningKind.WhatToCheck, MicIcons.Warning, "What to check",
    if (bluetooth) "Check the laptop is awake and close by, with Bluetooth on and PocketMic open."
    else "Check the laptop is awake, PocketMic is open there, and both use the same Wi-Fi or hotspot. No router? Switch to Bluetooth.",
    "Open connection",
)

val microphoneOff = Warning(
    WarningKind.MicrophoneOff, MicIcons.Mic, "Microphone access is off",
    "PocketMic can\u2019t start until you allow it in Android settings.", "Open app settings",
)

fun noLaptopChosen(laptop: String) = Warning(
    WarningKind.NoLaptop, MicIcons.Bluetooth, "No laptop chosen",
    "Pick $laptop once for Bluetooth and PocketMic will remember it.", "Choose laptop",
)

val notificationsOff = Warning(
    WarningKind.NotificationsOff, MicIcons.Bell, "Notifications are off",
    "The lock screen has Mute and Stop only if PocketMic is open when you lock the phone. Otherwise, come back to PocketMic to mute or stop.",
    "Allow notifications",
    spoken = "Notifications are off. The lock screen has Mute and Stop only if PocketMic is open when you lock the phone.",
)
