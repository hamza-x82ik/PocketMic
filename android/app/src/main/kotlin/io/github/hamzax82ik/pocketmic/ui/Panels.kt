package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Something that lies above a screen. While it is open, nothing behind it can be reached. */
sealed interface Overlay {
    val close: () -> Unit

    /** Rises from the lower edge. */
    class Panel(val title: String, override val close: () -> Unit, val content: @Composable ColumnScope.() -> Unit) : Overlay

    /** A question in the middle of the screen. */
    class Question(
        val title: String, val text: String, val no: String, val yes: String, override val close: () -> Unit,
        val destructive: Boolean = false, val onYes: () -> Unit,
    ) : Overlay
}

/** @param notice a short message at the bottom that goes away by itself. */
@Composable
fun WithOverlay(overlay: Overlay?, notice: String?, insets: WindowInsets, screen: @Composable () -> Unit) {
    val colors = LocalMicColors.current
    Box(Modifier.fillMaxSize()) {
        val behind = if (overlay == null) Modifier else Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false }
        Box(Modifier.fillMaxSize().then(behind)) { screen() }
        if (notice != null) Text(
            notice,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = 14.dp, end = 14.dp, bottom = 122.dp).widthIn(max = 560.dp).fillMaxWidth()
                .clip(RoundedCornerShape(12.dp)).background(colors.text).padding(horizontal = 16.dp, vertical = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = LocalMicType.current.supporting, color = colors.background,
        )
        if (overlay == null) return@Box
        // Behind a question it gets dark, at once. Behind a panel the status stays bright and readable.
        Box(
            Modifier.fillMaxSize().then(if (overlay is Overlay.Question) Modifier.background(Color.Black.copy(alpha = 0.6f)) else Modifier)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = overlay.close)
                .clearAndSetSemantics { },
        )
        when (overlay) {
            is Overlay.Panel -> RisingPanel(overlay, insets, Modifier.align(Alignment.BottomCenter))
            is Overlay.Question -> QuestionCard(overlay, insets, Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun RisingPanel(panel: Overlay.Panel, insets: WindowInsets, modifier: Modifier) = BoxWithConstraints(modifier, Alignment.BottomCenter) {
    val colors = LocalMicColors.current
    val still = LocalReducedMotion.current
    val tallest = maxHeight * 0.88f
    // 1 = completely below the screen, 0 = in place. A panel with another title rises again.
    val below = remember(panel.title) { Animatable(if (still) 0f else 1f) }
    LaunchedEffect(below) { below.animateTo(0f, tween(Motion.PANEL_MS, easing = Motion.Curve)) }
    Column(
        Modifier.graphicsLayer { translationY = size.height * below.value }
            .widthIn(max = 560.dp).fillMaxWidth().heightIn(max = tallest)
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(colors.panel)
            // Touches between the buttons must not reach the layer behind it, which would close the panel.
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = true) { }
            .semantics { paneTitle = panel.title }
            .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        Box(
            Modifier.padding(top = 8.dp, bottom = 4.dp).align(Alignment.CenterHorizontally).size(36.dp, 5.dp)
                .clip(CircleShape).background(colors.outline.copy(alpha = 0.6f)),
        )
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(panel.title, Modifier.weight(1f).semantics { heading() }, style = LocalMicType.current.panel, color = colors.text)
            RoundButton("Close", panel.close) { Icon(MicIcons.Close, null, Modifier.size(27.dp), tint = colors.text) }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = panel.content,
        )
    }
}

@Composable
private fun QuestionCard(question: Overlay.Question, insets: WindowInsets, modifier: Modifier) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    Column(
        modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal)).fillMaxHeight(0.92f).wrapContentHeight().padding(horizontal = 20.dp).widthIn(max = 480.dp).fillMaxWidth()
            .clip(RoundedCornerShape(28.dp)).background(colors.card)
            .clickable(remember { MutableInteractionSource() }, indication = null) { }
            .semantics { paneTitle = question.title }.verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(question.title, Modifier.semantics { heading() }, style = type.panel, color = colors.text)
        Text(question.text, style = type.body, color = colors.text)
        FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextLink(question.no, question.close, underlined = false)
            TextLink(question.yes, question.onYes, underlined = false, color = if (question.destructive) colors.destructive else colors.text)
        }
    }
}

// ---------- The contents of the panels ----------

@Composable
private fun Hint(text: String) = Text(text, style = LocalMicType.current.body, color = LocalMicColors.current.secondary)

/** @param inSession the level is only shown while the microphone is in use. */
@Composable
fun SensitivityPanel(
    gainDb: Int, onGain: (Int) -> Unit, inSession: Boolean, metering: Boolean, levelDb: () -> Float,
    reduceNoise: Boolean, onReduceNoise: (Boolean) -> Unit,
) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(decibels(gainDb), maxLines = 1, softWrap = false, style = type.page, color = colors.text)
        SmallButton("Back to 0 dB") { onGain(0) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton("Less sensitive", { onGain((gainDb - 1).coerceIn(GAIN)) }, colors.panelRaised) { Text("\u2212", style = type.body.copy(fontSize = 20.sp), color = colors.text) }
        GainSlider(gainDb, onGain, Modifier.weight(1f))
        RoundButton("More sensitive", { onGain((gainDb + 1).coerceIn(GAIN)) }, colors.panelRaised) { Text("+", style = type.body.copy(fontSize = 20.sp), color = colors.text) }
    }
    if (inSession) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BarMeter(rememberMeter(metering, levelDb))
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text("Quiet, \u221260 dB", style = type.supporting, color = colors.secondary)
                Text("Too loud, 0 dB", style = type.supporting, color = colors.secondary)
            }
        }
    } else Hint("Start first to see your level here while you adjust.")
    Hint("Raise it if you sound quiet with the phone on the desk. If the meter often reaches the top 3 dB, lower it.")
    SwitchRow(
        "Reduce noise and echo", if (inSession) "Stop to change this." else "Uses this phone\u2019s own filters. Results vary by phone.",
        reduceNoise, inSession, onReduceNoise,
    )
}

val GAIN = -12..24

@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    val colors = LocalMicColors.current
    val press = rememberPress()
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.shrinks(press).heightIn(min = 48.dp).clip(shape).background(colors.panelRaised)
            .clicks(press, shape, onClick = onClick).padding(horizontal = 17.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = LocalMicType.current.body, color = colors.text) }
}

@Composable
fun Nothing() = Text("Nothing needs your attention.", style = LocalMicType.current.body, color = LocalMicColors.current.text)

/** Works with a finger, with the arrow keys and with a screen reader. */
@Composable
private fun GainSlider(gainDb: Int, onGain: (Int) -> Unit, modifier: Modifier) {
    val colors = LocalMicColors.current
    val touches = remember { MutableInteractionSource() }
    val focused by touches.collectIsFocusedAsState()
    val change by rememberUpdatedState(onGain)
    val now by rememberUpdatedState(gainDb)
    val steps = GAIN.last - GAIN.first
    Box(
        modifier.height(48.dp)
            .semantics {
                contentDescription = "Sensitivity"
                stateDescription = decibels(gainDb)
                progressBarRangeInfo = ProgressBarRangeInfo(gainDb.toFloat(), GAIN.first.toFloat()..GAIN.last.toFloat(), steps - 1)
                setProgress { change(it.roundToInt().coerceIn(GAIN)); true }
            }
            .onKeyEvent {
                val way = when (it.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onKeyEvent false }
                if (it.type == KeyEventType.KeyDown) change((now + way).coerceIn(GAIN))
                true
            }
            .focusable(interactionSource = touches)
            .pointerInput(Unit) {
                val end = 8.5.dp.toPx()                      // the middle of the knob stops here
                fun set(x: Float) = change((GAIN.first + (x - end) / (size.width - 2 * end) * steps).roundToInt().coerceIn(GAIN))
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Sideways moves the knob, up and down still scrolls the panel.
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { touch, _ -> touch.consume(); set(touch.position.x) }
                    if (drag != null) horizontalDrag(drag.id) { it.consume(); set(it.position.x) }
                    else if (currentEvent.changes.none { it.isConsumed } && currentEvent.changes.none { it.pressed }) set(down.position.x)
                }
            }
            .drawBehind {
                val knob = 8.5.dp.toPx()
                val line = 8.dp.toPx()
                val top = Offset(0f, center.y - line / 2)
                val at = knob + (size.width - 2 * knob) * (gainDb - GAIN.first) / steps
                val round = CornerRadius(line / 2)
                drawRoundRect(colors.panelRaised, top, Size(size.width, line), round)
                drawRoundRect(colors.outline, top, Size(size.width, line), round, Stroke(1.dp.toPx()))
                drawRoundRect(colors.action, top, Size(at, line), round)
                drawCircle(colors.action, knob, Offset(at, center.y))
                if (focused) drawCircle(colors.signal, knob + 4.dp.toPx(), Offset(at, center.y), style = Stroke(3.dp.toPx()))
            },
    )
}

/** Values of the running connection. Null while there is none. */
class LinkReadings(val roundTripMs: Int, val dropped: Long, val connections: Int)

class ConnectionActions(
    val chooseBluetooth: (Boolean) -> Unit, val openAddress: () -> Unit, val chooseLaptop: () -> Unit,
    val highQuality: (Boolean) -> Unit, val openBatteryHelp: () -> Unit, val forget: () -> Unit,
)

@Composable
fun ConnectionPanel(
    bluetooth: Boolean, inSession: Boolean, address: String, chosenLaptop: String?, highQuality: Boolean,
    readings: LinkReadings?, actions: ConnectionActions,
) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    if (inSession) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(MicIcons.Lock, null, Modifier.size(23.dp), tint = colors.text)
        Text("Locked during a session. Stop to change these.", style = type.body, color = colors.text)
    }
    TransportChoice(bluetooth, actions.chooseBluetooth, enabled = !inSession, onPanel = true)
    if (bluetooth) {
        PanelRow(if (chosenLaptop == null) "Choose laptop" else "Change laptop", chosenLaptop ?: "None chosen yet", actions.chooseLaptop, inSession)
        SwitchRow("High quality", "Needs a strong Bluetooth link. Turn off if speech breaks up.", highQuality, inSession, actions.highQuality)
    } else {
        PanelRow("Laptop address", address, actions.openAddress, inSession)
    }
    PanelRow("Stops when the screen is off?", "Check battery settings", actions.openBatteryHelp)
    if (inSession) Column(Modifier.padding(vertical = 15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Reading("Round trip", readings?.let { "${it.roundTripMs} ms" })
        Reading("Dropped frames", readings?.dropped?.toString())
        Reading("Connections this session", readings?.connections?.toString())
    }
    WideButton("Forget this laptop", WideLook.Destructive, actions.forget, enabled = !inSession, locked = inSession)
}

@Composable
private fun Reading(name: String, value: String?) {
    val type = LocalMicType.current
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(14.dp)) {
        Text(name, Modifier.weight(1f), style = type.supporting, color = LocalMicColors.current.secondary)
        Text(value ?: "Unavailable", style = type.supporting, color = LocalMicColors.current.text)
    }
}

@Composable
fun AddressPanel(address: String, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(address) }
    Text(
        "PocketMic normally finds the laptop by itself. If it can\u2019t, type the address shown in Diagnostics on the laptop.",
        style = LocalMicType.current.body, color = LocalMicColors.current.text,
    )
    InputField("Address", text, { text = it.trim() }, onDone = { if (text.isNotEmpty()) onSave(text) })
    WideButton("Save address", WideLook.Main, { onSave(text) }, enabled = text.isNotEmpty())
}

@Composable
fun WarningPanel(warning: Warning, onAction: () -> Unit) {
    Text(warning.text, style = LocalMicType.current.body, color = LocalMicColors.current.text)
    WideButton(warning.action, WideLook.Main, onAction)
}

@Composable
fun BatteryPanel(onOpenSettings: () -> Unit) {
    Text(
        "Some phones stop apps to save battery. On Samsung phones, open Settings, then Battery, then Background usage limits, and add PocketMic to Never sleeping apps.",
        style = LocalMicType.current.body, color = LocalMicColors.current.text,
    )
    Hint("Menu names differ between Android versions.")
    WideButton("Open app settings", WideLook.OnPanel, onOpenSettings)
}
