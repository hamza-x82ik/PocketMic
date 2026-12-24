package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Ease
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.flow.collectLatest

// ---------- Pressing ----------

/** Mixes two colours like a browser does. The one of Compose looks greyer half way. */
fun mix(a: Color, b: Color, share: Float) = Color(
    a.red + (b.red - a.red) * share, a.green + (b.green - a.green) * share, a.blue + (b.blue - a.blue) * share, a.alpha + (b.alpha - a.alpha) * share,
)

/** A colour that glides to its new value. */
@Composable
fun glidingColor(target: Color, ms: Int, easing: Easing): Color {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val way = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = mix(from, to, way.value)
        to = target
        way.snapTo(0f)
        way.animateTo(1f, tween(ms, easing = easing))
    }
    return if (LocalReducedMotion.current) target else mix(from, to, way.value)
}

/** How a control answers to a finger. The click itself never waits for any of this. */
class Press(val touches: MutableInteractionSource, private val size: Animatable<Float, AnimationVector1D>) {
    val scale get() = size.value

    /** The control got its focus from a finger or a mouse. Then it needs no line around it. */
    var touched by mutableStateOf(false)
        internal set

    internal suspend fun follow(still: Boolean) = touches.interactions.collectLatest { change ->
        if (change is PressInteraction.Press) touched = true
        if (change is FocusInteraction.Unfocus) touched = false
        val target = when (change) {
            is PressInteraction.Press -> PRESSED
            is PressInteraction.Release, is PressInteraction.Cancel -> 1f
            else -> return@collectLatest
        }
        // Turning around half way takes half the time, like in the prototype.
        val way = abs(target - size.value) / (1f - PRESSED)
        if (still) size.snapTo(1f) else size.animateTo(target, tween((Motion.PRESS_MS * way).roundToInt(), easing = Motion.Curve))
    }

    private companion object { const val PRESSED = 0.96f }
}

@Composable
fun rememberPress(): Press {
    val press = remember { Press(MutableInteractionSource(), Animatable(1f)) }
    val still = LocalReducedMotion.current
    LaunchedEffect(press, still) { press.follow(still) }
    return press
}

/** Buttons shrink to 96 percent while pressed. Belongs before the background. */
fun Modifier.shrinks(press: Press) = graphicsLayer { scaleX = press.scale; scaleY = press.scale }

/** Makes something a button. With a keyboard, a line around it shows where the focus is. */
@Composable
fun Modifier.clicks(press: Press, shape: Shape, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val focused by press.touches.collectIsFocusedAsState()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    return (if (focused && keyboard && !press.touched) border(3.dp, LocalMicColors.current.signal, shape) else this)
        .onPreviewKeyEvent { press.touched = false; false }
        .clickable(press.touches, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** Rows do not shrink. They get darker at once, as long as the finger is down. */
@Composable
private fun Modifier.darkens(touches: MutableInteractionSource): Modifier {
    val pressed by touches.collectIsPressedAsState()
    return if (pressed) drawWithContent { drawContent(); drawRect(Color.Black.copy(alpha = 0.14f)) } else this
}

private const val DISABLED = 0.55f
private fun Modifier.dimmedIf(off: Boolean) = if (off) alpha(DISABLED) else this

// ---------- Buttons ----------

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
    modifier: Modifier = Modifier, spoken: String = label, enabled: Boolean = true,
) {
    val colors = LocalMicColors.current
    val (background, content) = when (look) {
        ButtonLook.Main -> colors.action to colors.onAction
        ButtonLook.Quiet -> colors.quiet to (if (colors.isDark) Color.White else colors.text)
        ButtonLook.Outlined -> Color.Transparent to colors.text
    }
    val press = rememberPress()
    Row(
        modifier.dimmedIf(!enabled).shrinks(press).heightIn(min = 64.dp).clip(CircleShape).background(background)
            .then(if (look == ButtonLook.Outlined) Modifier.border(2.5.dp, colors.text, CircleShape) else Modifier)
            .clicks(press, CircleShape, enabled, onClick = onClick)
            .padding(horizontal = PILL_EDGE),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(PILL_ICON), tint = content)
        Text(
            label, Modifier.clearAndSetSemantics { text = AnnotatedString(spoken) },
            style = LocalMicType.current.bodyStrong, color = content, textAlign = TextAlign.Center,
        )
    }
}

private val PILL_EDGE = 12.dp
private val PILL_GAP = 8.dp
private val PILL_ICON = 23.dp

/** How much room a [PillButton] needs for its label in one line, with the user's own text size. */
@Composable
fun pillWidth(label: String, icon: Boolean): Dp {
    val text = rememberTextMeasurer().measure(label, LocalMicType.current.bodyStrong, softWrap = false).size.width
    return with(LocalDensity.current) { (text + 1).toDp() } + PILL_EDGE * 2 + if (icon) PILL_ICON + PILL_GAP else 0.dp
}

enum class WideLook { Main, Second, OnPanel, Destructive }

/** The buttons of all other screens and panels. */
@Composable
fun WideButton(
    label: String, look: WideLook, onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, locked: Boolean = false,
) {
    val colors = LocalMicColors.current
    val (background, content) = when (look) {
        WideLook.Main -> colors.action to colors.onAction
        WideLook.Second -> colors.raised to colors.text
        WideLook.OnPanel -> colors.panelRaised to colors.text
        WideLook.Destructive -> Color.Transparent to colors.destructive
    }
    val press = rememberPress()
    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier.dimmedIf(!enabled).shrinks(press).heightIn(min = 56.dp).clip(shape).background(background)
            .clicks(press, shape, enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (locked) Icon(MicIcons.Lock, null, Modifier.size(23.dp), tint = content)
        Text(label, style = LocalMicType.current.bodyStrong, color = content, textAlign = TextAlign.Center)
    }
}

/** A round button with only an icon or a sign, such as Back, Close, minus and plus. */
@Composable
fun RoundButton(spoken: String, onClick: () -> Unit, background: Color = Color.Transparent, content: @Composable () -> Unit) {
    val press = rememberPress()
    Box(
        Modifier.shrinks(press).size(48.dp).clip(CircleShape).background(background)
            .clicks(press, CircleShape, onClick = onClick).semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** An underlined text button. */
@Composable
fun TextLink(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, underlined: Boolean = true, color: Color = LocalMicColors.current.text) {
    val press = rememberPress()
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.shrinks(press).heightIn(min = 48.dp).clip(shape).clicks(press, shape, onClick = onClick).padding(horizontal = if (underlined) 4.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = if (underlined) LocalMicType.current.supportingStrong else LocalMicType.current.bodyStrong
        Text(label, style = style.copy(textDecoration = if (underlined) TextDecoration.Underline else null), color = color)
    }
}

/** One small warning under the status. It opens a panel with the details. */
@Composable
fun WarningChip(icon: ImageVector, label: String, spoken: String, field: Field, onClick: () -> Unit) {
    val press = rememberPress()
    Row(
        Modifier.shrinks(press).heightIn(min = 48.dp).clip(CircleShape).background(field.content.copy(alpha = 0.14f))
            .clicks(press, CircleShape, onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = field.content)
        Text(
            label, Modifier.weight(1f, fill = false).clearAndSetSemantics { text = AnnotatedString(spoken) },
            style = LocalMicType.current.supportingStrong, color = field.content,
        )
        Icon(MicIcons.Forward, null, Modifier.size(15.dp), tint = field.content)
    }
}

// ---------- Rows and choices ----------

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
    val touches = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().darkens(touches).clickable(touches, LocalIndication.current, role = Role.Button, onClick = onClick)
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

/** A row on a panel. [locked] shows a padlock: during a session it cannot be changed. */
@Composable
fun PanelRow(title: String, detail: String, onClick: () -> Unit, locked: Boolean = false) {
    val colors = LocalMicColors.current
    val touches = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().dimmedIf(locked).darkens(touches)
            .clickable(touches, LocalIndication.current, enabled = !locked, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 6.8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        TitleAndDetail(title, detail, Modifier.weight(1f))
        Icon(if (locked) MicIcons.Lock else MicIcons.Forward, null, Modifier.size(20.dp), tint = colors.secondary)
    }
}

@Composable
private fun TitleAndDetail(title: String, detail: String, modifier: Modifier) = Column(modifier) {
    Text(title, style = LocalMicType.current.body, color = LocalMicColors.current.text)
    Text(detail, style = LocalMicType.current.supporting, color = LocalMicColors.current.secondary)
}

/** A row with a switch. The knob glides to the other side and gets longer under the finger. */
@Composable
fun SwitchRow(title: String, detail: String, checked: Boolean, locked: Boolean, onChange: (Boolean) -> Unit) {
    val touches = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, touches, indication = null, enabled = !locked, role = Role.Switch, onValueChange = onChange)
            .darkens(touches).heightIn(min = 48.dp).padding(vertical = 6.8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        TitleAndDetail(title, detail, Modifier.weight(1f))
        if (locked) Icon(MicIcons.Lock, null, Modifier.size(20.dp), tint = LocalMicColors.current.secondary)
        Knob(checked, locked, touches)
    }
}

@Composable
private fun Knob(checked: Boolean, locked: Boolean, touches: MutableInteractionSource) {
    val colors = LocalMicColors.current
    val still = LocalReducedMotion.current
    val pressed by touches.collectIsPressedAsState()
    val width by animateDpAsState(
        if (pressed) 34.dp else 28.dp, if (still) snap() else tween(Motion.STRETCH_MS, easing = Ease),
    )
    val left by animateDpAsState(
        if (!checked) 3.dp else if (pressed) 21.dp else 27.dp, if (still) snap() else tween(Motion.SWITCH_MS, easing = Motion.Curve),
    )
    val track = glidingColor(
        // Locked: paler, so that it does not look like something to press.
        (if (checked) colors.signal else colors.switchOff).let { if (locked) mix(it.grey(), it, 0.35f) else it }, Motion.SWITCH_MS, Ease,
    )
    Canvas(Modifier.size(58.dp, 34.dp).alpha(if (locked) 0.6f else 1f)) {
        drawRoundRect(track, cornerRadius = CornerRadius(17.dp.toPx()))
        val at = Offset(left.toPx(), 3.dp.toPx())
        val knob = Size(width.toPx(), 28.dp.toPx())
        for (i in 1..3) drawRoundRect(Color.Black.copy(alpha = 0.07f), at + Offset(0f, i.dp.toPx()), knob, CornerRadius(14.dp.toPx()))
        drawRoundRect(Color.White, at, knob, CornerRadius(14.dp.toPx()))
    }
}

private fun Color.grey() = luminance().let { light -> Color(sqrt(light), sqrt(light), sqrt(light)) }

/** One of two or more answers. The chosen one has a strong line around it. */
@Composable
fun ChoiceCard(
    title: String, detail: String, chosen: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, icon: ImageVector? = null, role: Role = Role.RadioButton, onPanel: Boolean = false,
) {
    val colors = LocalMicColors.current
    val press = rememberPress()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.dimmedIf(!enabled).shrinks(press).heightIn(min = 48.dp).clip(shape)
            .background(if (onPanel) colors.panelChoice else colors.card)
            .border(if (chosen) 2.5.dp else 1.dp, if (chosen) colors.action else colors.hairline, shape)
            .clicks(press, shape, enabled, role, onClick)
            .then(if (role == Role.RadioButton) Modifier.semantics { selected = chosen } else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(23.dp), tint = colors.text)
        TitleAndDetail(title, detail, Modifier.weight(1f))
    }
}

/** Next to each other, or below each other if the text is large. */
@Composable
fun TransportChoice(bluetooth: Boolean, onChoose: (Boolean) -> Unit, enabled: Boolean = true, onPanel: Boolean = false) {
    val wifi: @Composable (Modifier) -> Unit = {
        ChoiceCard("Wi-Fi or hotspot", "Easiest", !bluetooth, { onChoose(false) }, it, enabled, onPanel = onPanel)
    }
    val radio: @Composable (Modifier) -> Unit = {
        ChoiceCard("Bluetooth", "No router needed", bluetooth, { onChoose(true) }, it, enabled, onPanel = onPanel)
    }
    if (largeText()) Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        wifi(Modifier.fillMaxWidth())
        radio(Modifier.fillMaxWidth())
    } else Row(Modifier.selectableGroup().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        wifi(Modifier.weight(1f).fillMaxHeight())
        radio(Modifier.weight(1f).fillMaxHeight())
    }
}

/** Above this, side by side does not fit anymore. */
@Composable
fun largeText() = LocalDensity.current.fontScale > 1.2f

// ---------- Text parts ----------

@Composable
fun ErrorLine(message: String) {
    val colors = LocalMicColors.current
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(MicIcons.Warning, null, Modifier.size(20.dp), tint = colors.destructive)
        Text(message, style = LocalMicType.current.supporting, color = colors.destructive)
    }
}

/** A card that explains a problem and offers one way on. */
@Composable
fun WarningNote(title: String, message: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    Column(
        modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.card).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MicIcons.Warning, null, Modifier.size(20.dp), tint = colors.warning)
                Text(title, style = type.supportingStrong, color = colors.text)
            }
            Text(message, style = type.supporting, color = colors.text)
        }
        TextLink(action, onAction)
    }
}

@Composable
fun InputField(
    label: String, value: String, onChange: (String) -> Unit, hint: String = "", enabled: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text, code: Boolean = false, onDone: () -> Unit = {},
) {
    val colors = LocalMicColors.current
    val type = LocalMicType.current
    val touches = remember { MutableInteractionSource() }
    val focused by touches.collectIsFocusedAsState()
    val shape = RoundedCornerShape(18.dp)
    val style = if (code) type.supporting.copy(fontFamily = FontFamily.Monospace, fontSize = 24.sp, lineHeight = 34.sp, letterSpacing = 0.35.em) else type.supporting
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, Modifier.clearAndSetSemantics { }, style = type.supporting, color = colors.secondary)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().dimmedIf(!enabled).semantics { contentDescription = label },
            enabled = enabled, singleLine = true, interactionSource = touches,
            textStyle = style.copy(color = colors.text), cursorBrush = SolidColor(colors.text),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            decorationBox = { inner ->
                Box(
                    Modifier.heightIn(min = if (code) 66.dp else 54.dp).clip(shape).background(colors.card)
                        .border(2.dp, if (focused) colors.action else colors.outline, shape).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) Text(hint, Modifier.clearAndSetSemantics { }, style = style, color = colors.outline)
                    inner()
                }
            },
        )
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
