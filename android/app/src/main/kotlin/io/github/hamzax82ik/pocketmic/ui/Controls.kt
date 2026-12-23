package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

enum class ButtonLook { Main, Quiet, Outlined }

/**
 * The large buttons, such as Start, Mute and Stop. They shrink a little while pressed.
 * A press always counts at once: there is no delay and no time in which it is ignored.
 *
 * [spoken] is what a screen reader says, when the visible label alone is too short.
 */
@Composable
fun PillButton(
    label: String, icon: ImageVector?, look: ButtonLook, onClick: () -> Unit,
    modifier: Modifier = Modifier, spoken: String = label,
) {
    val colors = LocalMicColors.current
    val (background, content) = when (look) {
        ButtonLook.Main -> colors.action to colors.onAction
        ButtonLook.Quiet -> colors.quiet to (if (colors.isDark) Color.White else colors.text)
        ButtonLook.Outlined -> Color.Transparent to colors.text
    }
    val touches = remember { MutableInteractionSource() }
    Row(
        modifier.scale(pressScale(touches)).heightIn(min = 64.dp).clip(CircleShape).background(background)
            .then(if (look == ButtonLook.Outlined) Modifier.border(2.5.dp, colors.text, CircleShape) else Modifier)
            .clickable(touches, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(23.dp), tint = content)
        Text(
            label, Modifier.clearAndSetSemantics { text = AnnotatedString(spoken) },
            style = LocalMicType.current.bodyStrong, color = content, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun pressScale(touches: MutableInteractionSource): Float {
    val pressed by touches.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.96f else 1f,
        if (LocalReducedMotion.current) snap() else tween(Motion.PRESS_MS, easing = Motion.Curve),
    )
    return scale
}

/** Several rows on one card. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(LocalMicColors.current.card)) { content() }
}

/** A row that opens a panel. */
@Composable
fun SettingRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(23.dp), tint = colors.secondary)
        Column(Modifier.weight(1f)) {
            Text(title, style = type.body, color = colors.text)
            Text(value, style = type.supporting, color = colors.secondary)
        }
        Icon(MicIcons.Forward, null, Modifier.size(23.dp), tint = colors.secondary)
    }
}

/** How one station on the way to the laptop is drawn. */
enum class NodeLook { Off, Flowing, Ready, Muted, Problem }

@Composable
fun NodeCircle(icon: ImageVector, look: NodeLook, modifier: Modifier = Modifier) {
    val colors = LocalMicColors.current
    val (background, content) = when (look) {
        NodeLook.Off -> colors.raised to colors.text
        NodeLook.Flowing -> colors.signal to colors.onSignal
        NodeLook.Ready -> Color.Transparent to colors.text
        NodeLook.Muted -> colors.muted.background to colors.muted.content
        NodeLook.Problem -> colors.attention.background to colors.attention.content
    }
    Box(
        modifier.size(40.dp).clip(CircleShape).background(background)
            .then(if (look == NodeLook.Ready) Modifier.border(2.dp, colors.text, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(20.dp), tint = content) }
}

/** Centred text whose lines are about equally long, so that no single word is left over. */
@Composable
fun BalancedText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, minLines: Int = 1) {
    val measurer = rememberTextMeasurer()
    Text(
        text,
        modifier.layout { measurable, constraints ->
            // The narrowest width that needs no extra line.
            fun lines(width: Int) = measurer.measure(text, style, constraints = Constraints(maxWidth = width)).lineCount
            var wide = constraints.maxWidth
            val wanted = lines(wide)
            var narrow = wide / 2
            while (wanted > 1 && wide - narrow > 4) {
                val middle = (wide + narrow) / 2
                if (lines(middle) > wanted) narrow = middle else wide = middle
            }
            val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = wide))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
        style = style, color = color, textAlign = TextAlign.Center, minLines = minLines,
    )
}

/** Lets a screen reader read a group of texts as one sentence. */
fun Modifier.readAs(sentence: String) = clearAndSetSemantics { contentDescription = sentence }
