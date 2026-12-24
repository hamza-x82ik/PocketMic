package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Mute and Unmute are two commands. "Toggle" could unmute somebody who taps twice in a hurry. */
class HomeActions(
    val start: () -> Unit,
    val mute: () -> Unit,
    val unmute: () -> Unit,
    val stop: () -> Unit,
    val openSensitivity: () -> Unit,
    val openConnection: () -> Unit,
    val openWarning: () -> Unit,
    val pairAgain: () -> Unit,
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
                StatusField(facts, levelDb, actions.openWarning, wide, lying, insets, Modifier.weight(1f))
                Column(Modifier.align(Alignment.CenterHorizontally).windowInsetsPadding(sides).widthIn(max = 560.dp)) {
                    PathStrip(facts.stations, Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 12.dp))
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
        BoxWithConstraints(
            Modifier.align(Alignment.CenterHorizontally)
                .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
        ) {
            val wide = Modifier.fillMaxWidth()
            when (facts.buttons) {
                Buttons.Start -> PillButton("Start", MicIcons.Mic, ButtonLook.Main, actions.start, wide, enabled = facts.canStart)
                Buttons.TryAgain -> PillButton("Try again", MicIcons.Mic, ButtonLook.Main, actions.start, wide, enabled = facts.canStart)
                Buttons.PairAgain -> PillButton("Pair again", null, ButtonLook.Main, actions.pairAgain, wide)
                Buttons.Busy -> PillButton("Stopping\u2026", MicIcons.Stop, ButtonLook.Quiet, {}, wide, enabled = false)
                Buttons.Mute, Buttons.Unmute -> MuteAndStop(facts.buttons == Buttons.Unmute, actions, room = maxWidth)
            }
        }
    }
}

/**
 * Both buttons next to each other. With large text on a narrow phone, "Unmute" would break in the
 * middle. Then the icons go first, because the words say the same. If even that is too wide, Stop
 * comes below. The longer word always decides, so Stop never moves when the user mutes.
 */
@Composable
private fun MuteAndStop(muted: Boolean, actions: HomeActions, room: Dp) {
    val gap = 20.dp
    val stopWidth = 116.dp
    val first = pillWidth("Unmute", icon = true) + gap + max(pillWidth("Stop", icon = true), stopWidth)
    val withoutIcons = pillWidth("Unmute", icon = false) + gap + max(pillWidth("Stop", icon = false), stopWidth)
    val icons = first <= room

    val mute: @Composable (Modifier) -> Unit = {
        if (muted) PillButton("Unmute", MicIcons.Mic.takeIf { icons }, ButtonLook.Quiet, actions.unmute, it, spoken = "Muted. Tap to unmute")
        else PillButton("Mute", MicIcons.MicOff.takeIf { icons }, ButtonLook.Main, actions.mute, it)
    }
    val stop: @Composable (Modifier) -> Unit = {
        PillButton("Stop", MicIcons.Stop.takeIf { icons }, ButtonLook.Outlined, actions.stop, it)
    }
    if (icons || withoutIcons <= room) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) { mute(Modifier.weight(1f)); stop(Modifier.widthIn(min = stopWidth)) }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { mute(Modifier.fillMaxWidth()); stop(Modifier.fillMaxWidth()) }
    }
}

fun decibels(value: Int) = (if (value > 0) "+" else if (value < 0) "\u2212" else "") + abs(value) + " dB"

// ---------- The coloured status field ----------

fun MicColors.field(tone: Tone) = when (tone) {
    Tone.Idle -> idle
    Tone.Live -> live
    Tone.Muted -> muted
    Tone.Attention -> attention
}

@Composable
private fun StatusField(
    facts: HomeFacts, levelDb: () -> Float, openWarning: () -> Unit, screenWidth: Dp, lying: Boolean, insets: WindowInsets, modifier: Modifier,
) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    val still = LocalReducedMotion.current
    val target = colors.field(facts.tone)
    val background = glidingColor(target.background, Motion.STATUS_MS, Motion.Curve)
    val field = Field(background, target.content)
    val meter = rememberMeter(facts.metering, levelDb)
    val dark = facts.tone == Tone.Attention                 // the light meter colours do not show on yellow

    val picture: @Composable (Modifier) -> Unit = {
        MicMeter(
            meter, field, if (dark) field.content else colors.meter, if (dark) DARK_CLIPPING else colors.nearClipping, crossedOut = facts.crossedOut,
            it.width(if (largeText()) 84.dp else 112.dp),
        )
    }
    val words: @Composable () -> Unit = {
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StatusWord(facts.word, facts.tone, field, screenWidth)
            BalancedText(
                facts.sentence, type.body, field.content.copy(alpha = 0.92f), Modifier.padding(top = 8.dp).widthIn(max = 357.dp), minLines = 2,
            )
        }
        // Always reserved, so the word above never moves when a warning appears.
        Box(Modifier.padding(top = 4.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) { FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val warning = facts.warning
            when {
                facts.stillMuted -> Tag(MicIcons.MicOff, "Still muted", field)
                meter.tooLoud -> Tag(MicIcons.Warning, "Too loud. Lower Sensitivity.", field)
                warning != null -> WarningChip(warning.icon, warning.title, warning.spoken, field, openWarning)
                else -> meter.hint?.let { Text(it, style = type.supporting, color = field.content, textAlign = TextAlign.Center) }
            }
            facts.note?.let { Text(it, style = type.supporting, color = field.content) }
        } }
    }

    Column(
        modifier.fillMaxWidth().background(background)
            .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = 24.dp, end = 24.dp, bottom = if (lying) 8.dp else 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text("Duovaaz", style = type.bodyStrong, color = field.content)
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

private val DARK_CLIPPING = Color(0xFF7D1800)

@Composable
private fun Tag(icon: ImageVector, label: String, field: Field) {
    Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = field.content)
        Text(label, style = LocalMicType.current.supportingStrong, color = field.content)
    }
}

/** With a new colour, the word fades in and grows a little. New words on the same colour simply appear. */
@Composable
private fun StatusWord(word: String, tone: Tone, field: Field, screenWidth: Dp) {
    val still = LocalReducedMotion.current
    val shown = remember { arrayOfNulls<Tone>(1) }
    // A new one starts at 0 in the same moment as the new word, so the word never flashes.
    val arrival = remember(tone) { Animatable(if (shown[0] == null || still) 1f else 0f).also { shown[0] = tone } }
    LaunchedEffect(arrival) { arrival.animateTo(1f, tween(Motion.STATUS_MS, easing = Motion.Curve)) }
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

// ---------- The way to the laptop ----------

@Composable
private fun PathStrip(stations: List<Station>, modifier: Modifier) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    if (largeText()) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            stations.forEachIndexed { i, station -> Row(
                Modifier.readAs("${station.name}, ${station.state}").drawBehind {
                    if (i == 0) return@drawBehind
                    // A short piece between the two circles.
                    val thick = 3.dp.toPx()
                    val x = 20.dp.toPx()
                    drawLine(
                        if (station.soundArrives) colors.signal else colors.outline,
                        Offset(x, -11.dp.toPx()), Offset(x, 1.dp.toPx()), thick,
                        pathEffect = if (station.soundArrives) null else PathEffect.dashPathEffect(floatArrayOf(thick, thick)),
                    )
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NodeCircle(station.icon, station.look)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(station.name, style = type.supportingStrong, color = colors.text)
                    Text(station.state, style = type.supporting, color = colors.secondary)
                }
            } }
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
