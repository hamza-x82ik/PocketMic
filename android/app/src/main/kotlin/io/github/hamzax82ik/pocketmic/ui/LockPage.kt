package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * PocketMic's page on the lock screen. It has these buttons and no others, because anybody who holds
 * the locked phone can press them. Always dark, like in the design. All sizes come from the prototype.
 *
 * @param mark the small logo, crossed out while muted.
 */
@Composable
fun LockPage(
    card: SessionCard, clock: String, date: String, mark: Painter, insets: WindowInsets,
    onMute: () -> Unit, onUnmute: () -> Unit, onStop: () -> Unit, onUnlock: () -> Unit,
) = PocketMicTheme(dark = true, reducedMotion = LocalReducedMotion.current, font = LocalMicType.current.body.fontFamily!!) {
    val type = LocalMicType.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val screen = maxHeight
        // Fills the screen, with Unlock at its lower end. With large text it can be scrolled.
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = screen)
                .windowInsetsPadding(insets).padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // A phone on its side is not high enough for the full distance above the clock.
            Column(Modifier.padding(top = if (screen < 480.dp) 0.dp else 44.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // Large already, so the text size of the phone does not change it.
                with(LocalDensity.current) {
                    Text(
                        clock, maxLines = 1, softWrap = false, color = Color.White,
                        style = type.body.copy(
                            fontSize = 64.dp.toSp(), lineHeight = 70.4.dp.toSp(), letterSpacing = (-0.187f).dp.toSp(), fontWeight = FontWeight.Light,
                        ),
                    )
                }
                Text(date, Modifier.padding(bottom = 24.dp), style = type.body, color = Color.White, textAlign = TextAlign.Center)
                Card(card, mark, onMute, onUnmute, onStop)
            }
            Unlock(onUnlock)
        }
    }
}

@Composable
private fun Card(card: SessionCard, mark: Painter, onMute: () -> Unit, onUnmute: () -> Unit, onStop: () -> Unit) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    Column(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.card)
            .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(mark, null, Modifier.size(18.dp), tint = colors.secondary)
            Text("PocketMic", style = type.supporting, color = colors.secondary)
        }
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(card.title, style = type.bodyStrong, color = Color.White)
            if (card.text.isNotEmpty()) Text(card.text, style = type.body, color = Color.White)
        }
        // With large text, Stop moves to a line of its own.
        FlowRow(
            Modifier.padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Two commands instead of one switch: tapping Mute twice in a hurry must not unmute.
            CardButton(if (card.muted) "Unmute" else "Mute", null, if (card.muted) onUnmute else onMute)
            CardButton("Stop", MicIcons.Stop, onStop)
        }
    }
}

/** Filled without an icon, outlined with one. */
@Composable
private fun CardButton(label: String, icon: ImageVector?, onClick: () -> Unit) {
    val press = rememberPress()
    Row(
        Modifier.shrinks(press).defaultMinSize(minWidth = 64.dp, minHeight = 48.dp).clip(CircleShape)
            .then(if (icon == null) Modifier.background(LocalMicColors.current.quiet) else Modifier.border(2.dp, Color.White, CircleShape))
            .clicks(press, CircleShape, onClick = onClick).padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(23.dp), tint = Color.White)
        Text(label, style = LocalMicType.current.bodyStrong.copy(letterSpacing = 0.sp), color = Color.White)
    }
}

@Composable
private fun Unlock(onClick: () -> Unit) {
    val press = rememberPress()
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.shrinks(press).clip(shape).clicks(press, shape, onClick = onClick).padding(horizontal = 17.dp, vertical = 8.5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box { Icon(MicIcons.Lock, null, Modifier.size(23.dp), tint = Color.White) }
        Text("Unlock", style = LocalMicType.current.body.copy(letterSpacing = 0.sp), color = Color.White)
    }
}
