package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min

/*
 * The steps of pairing, one screen each. They only show values and report taps.
 * The pairing itself is done by PairingModel and the core module.
 */

/** Title and Back at the top, the buttons always at the bottom, the rest scrolls. */
@Composable
fun Page(title: String?, onBack: () -> Unit, insets: WindowInsets, buttons: @Composable ColumnScope.() -> Unit, body: @Composable ColumnScope.() -> Unit) {
    val colors = LocalMicColors.current
    Column(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
        if (title != null) Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 4.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton("Back", onBack) { Icon(MicIcons.Back, null, Modifier.size(23.dp), tint = colors.text) }
            Text(title, Modifier.semantics { heading() }, style = LocalMicType.current.bodyStrong, color = colors.text)
        }
        Column(
            Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp), content = body,
        )
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons,
        )
    }
}

@Composable
private fun Title(text: String) {
    // Very large text would leave no room for anything else, so titles stop growing at 40 dp.
    val type = LocalMicType.current.page
    val size = with(LocalDensity.current) { min(type.fontSize.toDp(), 40.dp).toSp() }
    Text(text, Modifier.semantics { heading() }, style = type.copy(fontSize = size, lineHeight = size * 1.1f), color = LocalMicColors.current.text)
}

@Composable
private fun Body(text: String, quiet: Boolean = false) =
    Text(text, style = LocalMicType.current.body, color = if (quiet) LocalMicColors.current.secondary else LocalMicColors.current.text)

// ---------- First launch ----------

/** @param logo the supplied logo. Only the app and the preview know where its file is. */
@Composable
fun FirstScreen(
    bluetooth: Boolean, onBluetooth: (Boolean) -> Unit, onScan: () -> Unit, onType: () -> Unit, enabled: Boolean, insets: WindowInsets,
    logo: @Composable () -> Unit,
) = Page(null, {}, insets, buttons = {
    // Not enabled while an earlier pairing is still waiting for its answer.
    WideButton(if (enabled) "Scan QR code" else "Pairing\u2026", WideLook.Main, onScan, enabled = enabled)
    if (!bluetooth) WideButton("Enter details by hand", WideLook.Second, onType, enabled = enabled)
}) {
    val type = LocalMicType.current
    val colors = LocalMicColors.current
    Box(Modifier.padding(top = 6.dp)) { logo() }
    Title("Use this phone as your laptop\u2019s microphone")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Step(1, "On the laptop, open PocketMic and choose ", "Pair phone")
        Step(2, "Scan the code it shows. Pairing never turns the mic on.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("How will they connect?", style = type.bodyStrong, color = colors.text)
        TransportChoice(bluetooth, onBluetooth)
        Text(
            if (bluetooth) "Pair the two devices in Bluetooth settings first, then scan the code."
            else "Both devices need the same Wi-Fi or hotspot. Internet isn\u2019t needed. Guest Wi-Fi may keep them apart.",
            style = type.supporting, color = colors.secondary,
        )
    }
}

@Composable
private fun Step(number: Int, text: String, strong: String? = null) {
    val type = LocalMicType.current
    val colors = LocalMicColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(colors.raised), contentAlignment = Alignment.Center) {
            Text("$number", style = type.supportingStrong, color = colors.text)
        }
        Text(buildAnnotatedString {
            append(text)
            if (strong != null) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(strong) }
                append(".")
            }
        }, style = type.body, color = colors.text)
    }
}

// ---------- Scanning ----------

/** A problem with a scanned code, with the next step in words. */
class ScanProblem(val title: String, val text: String)

/** @param camera the live picture. The app puts the scanner here, the preview an empty area. */
@Composable
fun ScanScreen(
    busy: Boolean, problem: ScanProblem?, canType: Boolean, onAgain: () -> Unit, onType: () -> Unit, onBack: () -> Unit,
    insets: WindowInsets, camera: @Composable () -> Unit,
) = Page("Scan QR code", onBack, insets, buttons = {
    if (canType) WideButton("Enter details by hand", WideLook.Second, onType, enabled = !busy)
}) {
    Box(
        Modifier.fillMaxWidth().height(290.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) Text("Pairing\u2026", style = LocalMicType.current.bodyStrong, color = Color.White) else if (problem == null) camera()
        Box(Modifier.size(218.dp).border(3.dp, Color.White, RoundedCornerShape(18.dp)))
    }
    when {
        problem != null && !busy -> WarningNote(problem.title, problem.text, "Scan again", onAgain)
        else -> Text(
            if (busy) "Checking the laptop\u2019s identity and saving the pairing." else "Point at the code on your laptop.",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = LocalMicType.current.body, color = LocalMicColors.current.text,
        )
    }
}

@Composable
fun CameraOffScreen(canType: Boolean, onType: () -> Unit, onSettings: () -> Unit, onBack: () -> Unit, insets: WindowInsets) =
    Page("Scan QR code", onBack, insets, buttons = {
        if (canType) WideButton("Enter details by hand", WideLook.Main, onType)
        WideButton("Open app settings", WideLook.Second, onSettings)
    }) {
        Title("Camera access is off")
        Body("PocketMic uses the camera only to read the pairing code." + if (canType) " You can also type the details instead." else "")
    }

// ---------- Pairing by typing ----------

@Composable
fun AddressScreen(
    host: String, onHost: (String) -> Unit, port: String, onPort: (String) -> Unit, busy: Boolean, error: String?, canContinue: Boolean,
    onContinue: () -> Unit, onBack: () -> Unit, insets: WindowInsets,
) = Page("Laptop details", onBack, insets, buttons = {
    WideButton(if (busy) "Contacting laptop\u2026" else "Continue", WideLook.Main, onContinue, enabled = canContinue && !busy)
}) {
    Body("On the laptop, choose Pair phone, then Pair by typing instead.")
    // Not editable during the lookup: the fingerprint must belong to the address on the screen.
    InputField("Laptop address", host, onHost, hint = "192.0.2.24", enabled = !busy)
    InputField("Port", port, onPort, enabled = !busy, keyboard = KeyboardType.Number)
    if (error != null) ErrorLine(error)
}

/** Both answers look the same on purpose, so that nobody taps the bright one without reading. */
@Composable
fun FingerprintScreen(groups: List<String>, onSame: () -> Unit, onDifferent: () -> Unit, onBack: () -> Unit, insets: WindowInsets) =
    Page("Compare fingerprint", onBack, insets, buttons = {
        if (largeText()) {
            WideButton("They match", WideLook.Second, onSame)
            WideButton("They\u2019re different", WideLook.Second, onDifferent)
        } else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("They match", WideLook.Second, onSame, Modifier.weight(1f).fillMaxHeight())
            WideButton("They\u2019re different", WideLook.Second, onDifferent, Modifier.weight(1f).fillMaxHeight())
        }
    }) {
        Body("Every group must match the fingerprint on the laptop.")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalMicColors.current.card).padding(horizontal = 8.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (row in groups.chunked(if (largeText()) 2 else 4)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                for (group in row) Text(
                    group, Modifier.weight(1f).semantics { contentDescription = group.toList().joinToString(" ") },
                    style = LocalMicType.current.body.copy(fontFamily = FontFamily.Monospace, letterSpacing = 0.02.em), color = LocalMicColors.current.text,
                    textAlign = TextAlign.Center, maxLines = 1,
                )
            }
        }
        Body("If any character differs, stop. Another device may be pretending to be your laptop.", quiet = true)
    }

@Composable
fun MismatchScreen(onAgain: () -> Unit, onBack: () -> Unit, insets: WindowInsets) = Page("Pairing cancelled", onBack, insets, buttons = {
    WideButton("Start again", WideLook.Main, onAgain)
    WideButton("Cancel", WideLook.Second, onBack)
}) {
    Title("Nothing was paired")
    Body("The fingerprints didn\u2019t match, so PocketMic disconnected and saved nothing.")
    Body("Check the address on the laptop. If it\u2019s right and the fingerprint still differs, use a different network or Bluetooth.")
}

@Composable
fun CodeScreen(
    code: String, onCode: (String) -> Unit, busy: Boolean, error: String?, onPair: () -> Unit, onBack: () -> Unit, insets: WindowInsets,
) = Page("Pairing code", onBack, insets, buttons = {
    WideButton(if (busy) "Pairing\u2026" else "Pair", WideLook.Main, onPair, enabled = code.length == 6 && !busy)
}) {
    Body("Type the six-digit code from the laptop.")
    InputField("Code", code, onCode, enabled = !busy, keyboard = KeyboardType.NumberPassword, code = true, onDone = { if (code.length == 6 && !busy) onPair() })
    if (error != null) ErrorLine(error)
}

// ---------- Bluetooth ----------

@Composable
fun NearbyOffScreen(onSettings: () -> Unit, onBack: () -> Unit, insets: WindowInsets) = Page("Bluetooth", onBack, insets, buttons = {
    WideButton("Open app settings", WideLook.Main, onSettings)
}) {
    Title("Nearby devices access is off")
    Body("Android needs it before PocketMic can see your paired laptop. You can use Wi-Fi without it.")
}

/** A device that is already paired in Android. */
class BluetoothChoice(val name: String, val address: String, val computer: Boolean)

@Composable
fun ChooseLaptopScreen(
    bluetoothOn: Boolean, devices: List<BluetoothChoice>, onChoose: (String) -> Unit, onSettings: () -> Unit, onBack: () -> Unit, insets: WindowInsets,
) {
    val needsSettings = !bluetoothOn || devices.isEmpty()
    Page("Choose laptop", onBack, insets, buttons = {
        WideButton("Open Bluetooth settings", if (needsSettings) WideLook.Main else WideLook.Second, onSettings)
    }) {
        if (!bluetoothOn) {
            Title("Bluetooth is off")
            Body("Turn it on to see your laptop.")
        } else if (devices.isEmpty()) {
            Title("No paired laptop yet")
            Body("Pair the phone and laptop in Bluetooth settings first. On Windows, open Settings, then Bluetooth & devices.")
            Body("That pairing only introduces the devices. PocketMic still does its own pairing.", quiet = true)
        } else {
            Body("Which one is your laptop?")
            for (device in devices) ChoiceCard(
                device.name, "Paired", false, { onChoose(device.address) }, Modifier.fillMaxWidth(),
                icon = if (device.computer) MicIcons.Laptop else MicIcons.Bluetooth, role = Role.Button,
            )
            Body("Not listed? Pair it in Bluetooth settings.", quiet = true)
        }
    }
}
