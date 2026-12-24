import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.Buttons
import io.github.hamzax82ik.pocketmic.ui.HomeFacts
import io.github.hamzax82ik.pocketmic.ui.MicIcons
import io.github.hamzax82ik.pocketmic.ui.Navigator
import io.github.hamzax82ik.pocketmic.ui.NodeLook
import io.github.hamzax82ik.pocketmic.ui.Page
import io.github.hamzax82ik.pocketmic.ui.PhoneScreens
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.ScanProblem
import io.github.hamzax82ik.pocketmic.ui.Sheet
import io.github.hamzax82ik.pocketmic.ui.Tone
import io.github.hamzax82ik.pocketmic.ui.Warning
import io.github.hamzax82ik.pocketmic.ui.microphoneOff
import io.github.hamzax82ik.pocketmic.ui.noLaptopChosen
import io.github.hamzax82ik.pocketmic.ui.notificationsOff
import io.github.hamzax82ik.pocketmic.ui.stations
import java.io.File
import org.jetbrains.skia.EncodedImageFormat

/** Roboto is the font of Android. Without this file the pictures use the font of the computer. */
val roboto: FontFamily = listOf("ui-preview/fonts/Roboto.ttf", "fonts/Roboto.ttf").map(::File).firstOrNull { it.exists() }?.let { file ->
    FontFamily(listOf(FontWeight.Normal, FontWeight.SemiBold).map { weight ->
        Font(file, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    })
} ?: FontFamily.Default.also { println("Roboto was not found. The text looks different from a phone.") }

/** 30 dp stand for the status bar of Android, which these pictures do not contain. */
val statusBar = WindowInsets(top = 30.dp)

private class Look(val dark: Boolean = true, val width: Int = 360, val height: Int = 800, val text: Float = 1f)

/** Runs the screen for one simulated second, so that the meter shows a level and every movement has ended. */
private fun picture(file: File, look: Look, prepare: SampleBackend.(Navigator) -> Unit) {
    val app = SampleBackend()
    val nav = Navigator(app)
    var frame = 0
    val length = if ("quiet" in file.name) 200 else 50          // the hint appears after three quiet seconds
    app.sampleLevel = { if (frame < 25) -19f else -21f }        // one louder sound, then a steady one
    app.prepare(nav)
    val scene = ImageComposeScene(look.width, look.height, Density(1f, look.text)) {
        PocketMicTheme(look.dark, font = roboto) { PhoneScreens(app, nav, statusBar) }
    }
    var image = scene.render(0)
    while (++frame <= length) image = scene.render(frame * 20_000_000L)
    file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}

/** Live, with everything that belongs to it. */
private fun SampleBackend.live() {
    microphoneOn = true
    state = SessionState.Live("HP ZBook")
}

private val L = "HP ZBook"

/** Every state of the phone app. The names are those of the reference pictures, if there is one. */
private val screens: Map<String, SampleBackend.(Navigator) -> Unit> = linkedMapOf(
    "ready" to { },
    "connecting" to { state = SessionState.Connecting; microphoneOn = true },
    "connecting, looking" to { state = SessionState.Connecting },
    "connecting, muted" to { state = SessionState.Connecting; microphoneOn = true; muted = true },
    "live" to { live() },
    "live, too loud" to { live(); sampleLevel = { -1f } },
    "live, quiet" to { live(); sampleLevel = { -56f } },
    "muted" to { live(); mute() },
    "interrupted" to { live(); silenced = true },
    "reconnecting" to { live(); state = SessionState.Reconnecting("") },
    "reconnecting, muted" to { live(); muted = true; state = SessionState.Reconnecting("") },
    "stopped, timeout" to { state = SessionState.Stopped("", "gave_up") },
    "stopped by laptop" to { state = SessionState.Stopped("", "stopped_by_laptop") },
    "stopped, unknown phone" to { state = SessionState.Stopped("", "auth_failed") },
    "stopped, not released" to {
        state = SessionState.Stopped("Stopped, but Android has not released the microphone. Close Duovaaz in the list of recent apps and open it again.")
    },
    "ready, just stopped" to { released = false },
    "warning, microphone" to { warning = microphoneOff; canStart = false },
    "warning, no laptop" to { bluetooth = true; warning = noLaptopChosen(L) },
    "warning, lock screen" to { live(); sampleLevel = { -30f }; warning = notificationsOff },
    "warning panel" to { warning = notificationsOff; it.sheet = Sheet.Warning },
    "sensitivity" to { gainDb = 6; it.sheet = Sheet.Sensitivity },
    "sensitivity, live" to { live(); it.sheet = Sheet.Sensitivity },
    "connection" to { it.sheet = Sheet.Connection },
    "connection, live" to { live(); it.sheet = Sheet.Connection },
    "connection, bluetooth" to { bluetooth = true; chosenLaptop = L; highQuality = true; it.sheet = Sheet.Connection },
    "address" to { it.sheet = Sheet.Address },
    "screen off" to { it.sheet = Sheet.Battery },
    "forget" to { it.sheet = Sheet.Forget },
    "notice" to { it.notice = "Paired with $L" },
    "first" to { laptop = null },
    "first, bluetooth" to { laptop = null; pairOverBluetooth = true },
    "why camera" to { laptop = null; it.sheet = Sheet.WhyCamera },
    "scan" to { laptop = null; it.page = Page.Scan },
    "scan, pairing" to { laptop = null; busy = true; it.page = Page.Scan },
    "scan, wrong code" to { laptop = null; scanProblem = ScanProblem("That isn\u2019t a Duovaaz code", "Scan the code in the Pair phone window on your laptop."); it.page = Page.Scan },
    "camera off" to { laptop = null; it.page = Page.CameraOff },
    "details" to { laptop = null; typing = true; host = "192.0.2.24" },
    "details, no answer" to { laptop = null; typing = true; host = "192.0.2.24"; pairingError = "The laptop did not answer. Check the address, and that both are on the same network." },
    "fingerprint" to { laptop = null; typing = true; fingerprint = SAMPLE_PRINT },
    "mismatch" to { laptop = null; it.page = Page.Mismatch },
    "code" to { laptop = null; typing = true; fingerprint = SAMPLE_PRINT; code = "042617"; it.compared = true },
    "nearby off" to { it.page = Page.NearbyOff },
    "choose laptop" to { it.page = Page.ChooseLaptop },
    "bluetooth off" to { bluetoothOn = false; it.page = Page.ChooseLaptop },
    "no paired laptop" to { pairedDevices = emptyList(); it.page = Page.ChooseLaptop },
)

/** Part of the design, but the app cannot know these things yet. See BACKEND_REQUIREMENTS.md. */
private val onlyPreview: Map<String, SampleBackend.(Navigator) -> Unit> = linkedMapOf(
    "stopping" to {
        instead = HomeFacts(Tone.Idle, "Stopping\u2026", "Turning the mic off.", stations(
            L, false, false, NodeLook.Ready to "On", NodeLook.Off to "Not in use", NodeLook.Off to "Remembered", 0), Buttons.Busy)
    },
    "no laptop output" to {
        instead = HomeFacts(
            Tone.Attention, "No output", "$L lost its audio output, so your call can\u2019t hear you. Fix it on the laptop.",
            stations(L, false, false, NodeLook.Flowing to "On", NodeLook.Flowing to "Connected", NodeLook.Problem to "No output", 2), Buttons.Mute, metering = true,
        )
    },
    "reconnecting, countdown" to {
        live(); state = SessionState.Reconnecting(""); instead = facts.copy(note = "Stops trying in 0:43")
    },
    "pairing not saved" to {
        warning = Warning(io.github.hamzax82ik.pocketmic.ui.WarningKind.WhatToCheck, MicIcons.Warning, "Pairing not saved", "", "")
    },
)

/** Arguments: the folder, then the shapes to draw. Without a shape, all of them. */
fun main(args: Array<String>) {
    val shapes = mapOf(
        "dark" to Look(), "light" to Look(dark = false),
        "320x700 text 160" to Look(width = 320, height = 700, text = 1.6f), "landscape" to Look(width = 800, height = 360),
    ).filterKeys { args.size == 1 || it in args }
    for ((shape, look) in shapes) {
        val folder = File(args[0], shape).apply { deleteRecursively(); mkdirs() }
        for ((name, prepare) in screens) picture(File(folder, "$name.png"), look, prepare)
        for ((name, prepare) in onlyPreview) picture(File(folder, "preview only, $name.png"), look, prepare)
        println("Saved ${folder.list()!!.size} pictures in $folder")
    }
}
