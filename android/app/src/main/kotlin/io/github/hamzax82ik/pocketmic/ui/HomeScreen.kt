package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** The three everyday states of the main screen. */
enum class HomeState { Ready, Live, Muted }

/** Everything the main screen shows, as plain values. */
data class HomeFacts(
    val state: HomeState,
    val laptop: String,
    val bluetooth: Boolean = false,
    val gainDb: Int = 0,
)

/** Mute and Unmute are two commands. "Toggle" could unmute somebody who taps twice in a hurry. */
class HomeActions(
    val start: () -> Unit,
    val mute: () -> Unit,
    val unmute: () -> Unit,
    val stop: () -> Unit,
    val openSensitivity: () -> Unit,
    val openConnection: () -> Unit,
)

/** The part above scrolls if it has to. The buttons always stay where they are. */
@Composable
fun HomeScreen(facts: HomeFacts, levelDb: () -> Float, actions: HomeActions, insets: WindowInsets) {
    val colors = LocalMicColors.current
    val sides = insets.only(WindowInsetsSides.Horizontal)
    Column(Modifier.fillMaxSize().background(colors.background)) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth
            // A phone on its side is too low for picture and words below each other. The status must stay visible.
            val lying = maxWidth > 560.dp && maxHeight < 440.dp
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).height(IntrinsicSize.Min),
            ) {
                StatusField(facts, levelDb, wide, lying, insets, Modifier.weight(1f))
                Column(Modifier.align(Alignment.CenterHorizontally).windowInsetsPadding(sides).widthIn(max = 560.dp)) {
                    PathStrip(facts, Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 12.dp))
                    RowGroup(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) {
                        SettingRow(MicIcons.Mic, "Sensitivity", decibels(facts.gainDb), actions.openSensitivity)
                        HorizontalDivider(color = colors.hairline)
                        SettingRow(
                            if (facts.bluetooth) MicIcons.Bluetooth else MicIcons.Wifi, "Connection",
                            if (facts.bluetooth) "Bluetooth, no router needed" else "Wi-Fi or hotspot", actions.openConnection,
                        )
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.CenterHorizontally)
                .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (facts.state) {
                HomeState.Ready -> PillButton("Start", MicIcons.Mic, ButtonLook.Main, actions.start, Modifier.weight(1f))
                HomeState.Live -> PillButton("Mute", MicIcons.MicOff, ButtonLook.Main, actions.mute, Modifier.weight(1f))
                HomeState.Muted -> PillButton(
                    "Unmute", MicIcons.Mic, ButtonLook.Quiet, actions.unmute, Modifier.weight(1f), spoken = "Muted. Tap to unmute",
                )
            }
            if (facts.state != HomeState.Ready) {
                PillButton("Stop", MicIcons.Stop, ButtonLook.Outlined, actions.stop, Modifier.widthIn(min = 116.dp))
            }
        }
    }
}

fun decibels(value: Int) = (if (value > 0) "+" else if (value < 0) "\u2212" else "") + abs(value) + " dB"

// ---------- The coloured status field ----------

@Composable
private fun StatusField(
    facts: HomeFacts, levelDb: () -> Float, screenWidth: Dp, lying: Boolean, insets: WindowInsets, modifier: Modifier,
) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    val still = LocalReducedMotion.current
    val (target, word, detail) = when (facts.state) {
        HomeState.Ready -> Triple(colors.idle, "Ready", "Mic off. Tap Start to send your voice to ${facts.laptop}.")
        HomeState.Live -> Triple(colors.live, "Live", "Your voice is going to ${facts.laptop}.")
        HomeState.Muted -> Triple(colors.muted, "Muted", "No voice being sent. The mic stays ready until you tap Stop.")
    }
    val background by animateColorAsState(
        target.background, if (still) snap() else tween(Motion.STATUS_MS, easing = Motion.Curve),
    )
    val field = Field(background, target.content)
    val meter = rememberMeter(facts.state == HomeState.Live, levelDb)

    val picture: @Composable (Modifier) -> Unit = {
        MicMeter(
            meter, field, colors.meter, colors.nearClipping, crossedOut = facts.state == HomeState.Muted,
            it.width(if (largeText()) 84.dp else 112.dp),
        )
    }
    val words: @Composable () -> Unit = {
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StatusWord(word, field, screenWidth)
            BalancedText(
                detail, type.body, field.content.copy(alpha = 0.92f), Modifier.padding(top = 8.dp).widthIn(max = 357.dp), minLines = 2,
            )
        }
        // Always reserved, so the word above never moves when a warning appears.
        Box(Modifier.padding(top = 4.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            if (meter.tooLoud) Text("Too loud. Lower Sensitivity.", style = type.supportingStrong, color = field.content)
        }
    }

    Column(
        modifier.fillMaxWidth().background(background)
            .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = 24.dp, end = 24.dp, bottom = if (lying) 8.dp else 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text("PocketMic", style = type.bodyStrong, color = field.content)
        }
        if (lying) {
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
                picture(Modifier.height(160.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) { words() }
            }
        } else {
            picture(
                Modifier.padding(top = 4.dp, bottom = 20.dp).weight(1f, fill = false)
                    .heightIn(min = 150.dp, max = 270.dp).fillMaxHeight(),
            )
            words()
        }
    }
}

@Composable
private fun StatusWord(word: String, field: Field, screenWidth: Dp) {
    val still = LocalReducedMotion.current
    val arrival = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(word) }
    LaunchedEffect(word) {
        if (word == shown || still) return@LaunchedEffect
        shown = word
        arrival.snapTo(0f)
        arrival.animateTo(1f, tween(Motion.STATUS_MS, easing = Motion.Curve))
    }
    // Large, but the longest word still has to fit on a narrow phone with large text.
    val size = with(LocalDensity.current) { min(min(56.sp.toDp(), 60.dp), screenWidth * 0.14f).toSp() }
    Text(
        word,
        Modifier.semantics { heading() }.graphicsLayer {
            alpha = 0.2f + 0.8f * arrival.value
            scaleX = 0.94f + 0.06f * arrival.value
            scaleY = scaleX
        },
        style = LocalMicType.current.status.copy(fontSize = size), color = field.content, textAlign = TextAlign.Center,
    )
}

/** Above this, side by side does not fit anymore. */
@Composable
private fun largeText() = LocalDensity.current.fontScale > 1.2f

// ---------- The way to the laptop ----------

private class Station(val icon: ImageVector, val look: NodeLook, val name: String, val state: String, val soundArrives: Boolean = false)

private fun stations(facts: HomeFacts): List<Station> {
    val live = facts.state == HomeState.Live
    val muted = facts.state == HomeState.Muted
    return listOf(
        Station(
            if (muted) MicIcons.MicOff else MicIcons.Mic,
            if (live) NodeLook.Flowing else if (muted) NodeLook.Muted else NodeLook.Off,
            "Phone mic", if (live) "On" else if (muted) "Muted" else "Off",
        ),
        Station(
            if (facts.bluetooth) MicIcons.Bluetooth else MicIcons.Wifi,
            if (live) NodeLook.Flowing else if (muted) NodeLook.Ready else NodeLook.Off,
            if (facts.bluetooth) "Bluetooth" else "Wi-Fi", if (live || muted) "Connected" else "Not in use", live,
        ),
        Station(
            MicIcons.Laptop, if (live) NodeLook.Flowing else NodeLook.Off,
            facts.laptop, if (live) "Receiving" else if (muted) "No voice sent" else "Remembered", live,
        ),
    )
}

@Composable
private fun PathStrip(facts: HomeFacts, modifier: Modifier) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    val stations = stations(facts)
    if (largeText()) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (station in stations) Row(Modifier.readAs("${station.name}, ${station.state}"), verticalAlignment = Alignment.CenterVertically) {
                NodeCircle(station.icon, station.look)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(station.name, style = type.supportingStrong, color = colors.text)
                    Text(station.state, style = type.supporting, color = colors.secondary)
                }
            }
        }
        return
    }
    Row(modifier.fillMaxWidth()) {
        stations.forEachIndexed { i, station ->
            Column(
                Modifier.weight(1f).readAs("${station.name}, ${station.state}").drawBehind {
                    if (i == 0) return@drawBehind
                    // From the previous circle to this one, with a small gap on both sides.
                    val gap = 24.dp.toPx()
                    val thick = 3.dp.toPx()
                    drawLine(
                        if (station.soundArrives) colors.signal else colors.outline,
                        Offset(-size.width / 2 + gap, 20.dp.toPx()), Offset(size.width / 2 - gap, 20.dp.toPx()), thick,
                        pathEffect = if (station.soundArrives) null else PathEffect.dashPathEffect(floatArrayOf(thick, thick)),
                    )
                }.padding(horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                NodeCircle(station.icon, station.look)
                Text(station.name, Modifier.padding(top = 5.dp), style = type.supportingStrong, color = colors.text, textAlign = TextAlign.Center)
                Text(station.state, style = type.supporting, color = colors.secondary, textAlign = TextAlign.Center)
            }
        }
    }
}
