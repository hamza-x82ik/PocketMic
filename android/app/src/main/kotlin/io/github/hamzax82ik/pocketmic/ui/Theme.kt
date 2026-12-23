package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * The design system of the phone app: colours, type and motion in one place.
 *
 * Nothing in this package knows Android, the service or the network. Every screen gets
 * plain values and functions. So the preview module can draw the same code on a computer.
 */

/** A coloured area and what is written on it. */
@Immutable
class Field(val background: Color, val content: Color)

@Immutable
class MicColors(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val raised: Color,
    val outline: Color,
    val hairline: Color,
    val text: Color,
    val secondary: Color,
    val action: Color,
    val onAction: Color,
    /** Sound is flowing. Not used for anything else, except switches. */
    val signal: Color,
    val onSignal: Color,
    val destructive: Color,
    /** Symbols that warn, on a dark or light card. */
    val warning: Color,
    /** The background of a panel, the answers to choose from, and the buttons on it. */
    val panel: Color,
    val panelChoice: Color,
    val panelRaised: Color,
    /** The Unmute button. Quieter than Stop on purpose. */
    val quiet: Color,
    val switchOff: Color,
    val idle: Field,
    val live: Field,
    val muted: Field,
    val attention: Field,
) {
    /** The lit part of the level meter, on every field except the amber one. */
    val meter = Color(0xFFAEF7EA)
    val nearClipping = Color(0xFFFF8A70)
}

val DarkMicColors = MicColors(
    isDark = true,
    background = Color(0xFF000000),
    card = Color(0xFF1D1D1F),
    raised = Color(0xFF2C2C2E),
    outline = Color(0xFF6E6E73),
    hairline = Color(0x1FFFFFFF),
    text = Color(0xFFF5F5F7),
    secondary = Color(0xFFA8A8AD),
    action = Color(0xFFF5F5F7),
    onAction = Color(0xFF1D1D1F),
    signal = Color(0xFF5CC4B3),
    onSignal = Color(0xFF04231F),
    destructive = Color(0xFFFF9D8F),
    warning = Color(0xFFF0A93B),
    panel = Color(0xFF2C2C2E),
    panelChoice = Color(0xFF2C2C2E),
    panelRaised = Color(0xFF3A3A3D),
    quiet = Color(0xFF3A3A3D),
    switchOff = Color(0xFF55555A),
    idle = Field(Color(0xFF1D1D1F), Color(0xFFF5F5F7)),
    live = Field(Color(0xFF087B6F), Color.White),
    muted = Field(Color(0xFFF5F5F7), Color(0xFF1D1D1F)),
    attention = Field(Color(0xFFF0A93B), Color(0xFF241700)),
)

val LightMicColors = MicColors(
    isDark = false,
    background = Color(0xFFF5F5F7),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFE8E8ED),
    outline = Color(0xFF85858A),
    hairline = Color(0x1A000000),
    text = Color(0xFF1D1D1F),
    secondary = Color(0xFF606065),
    action = Color(0xFF1D1D1F),
    onAction = Color.White,
    signal = Color(0xFF0A7A6E),
    onSignal = Color.White,
    destructive = Color(0xFFB02A1C),
    warning = Color(0xFF885300),
    panel = Color(0xFFFFFFFF),
    panelChoice = Color(0xFFF5F5F7),
    panelRaised = Color(0xFFE8E8ED),
    quiet = Color(0xFFD6D6DB),
    switchOff = Color(0xFFC3C3C9),
    idle = Field(Color(0xFFFFFFFF), Color(0xFF1D1D1F)),
    live = Field(Color(0xFF087B6F), Color.White),
    muted = Field(Color(0xFF1D1D1F), Color(0xFFF5F5F7)),
    attention = Field(Color(0xFFF5B754), Color(0xFF241700)),
)

/** Five sizes: the status word 50, page titles 32, panel titles 20, body 17, supporting 15. Two weights. */
@Immutable
class MicType(font: FontFamily) {
    private val base = TextStyle(
        fontFamily = font, fontWeight = FontWeight.Normal, letterSpacing = (-0.011).em,
        // Every line is exactly as high as the design says, also the first and the last one.
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    /** The size of the status word also depends on the width of the screen. See StatusField. */
    val status = base.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.035).em, lineHeight = 1.05.em)
    val page = base.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.022).em, fontSize = 32.sp, lineHeight = 35.sp)
    val panel = base.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp)
    val body = base.copy(fontSize = 17.sp, lineHeight = 24.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val supporting = base.copy(fontSize = 15.sp, lineHeight = 21.sp)
    val supportingStrong = supporting.copy(fontWeight = FontWeight.SemiBold)
}

/** Everything moves on one curve. With reduced motion nothing moves at all. */
object Motion {
    val Curve = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    const val STATUS_MS = 400
    const val PRESS_MS = 180
    const val PANEL_MS = 420
    const val SWITCH_MS = 280
    const val STRETCH_MS = 200
}

val LocalMicColors = staticCompositionLocalOf { DarkMicColors }
val LocalMicType = staticCompositionLocalOf { MicType(FontFamily.Default) }
val LocalReducedMotion = staticCompositionLocalOf { false }

/** The default font is Roboto on Android. Only the preview on a computer has to name it. */
@Composable
fun PocketMicTheme(
    dark: Boolean,
    reducedMotion: Boolean = false,
    font: FontFamily = FontFamily.Default,
    content: @Composable () -> Unit,
) {
    val colors = if (dark) DarkMicColors else LightMicColors
    // The same colours for the parts that come from Material, such as sheets and text fields.
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val material = base.copy(
        primary = colors.action, onPrimary = colors.onAction,
        background = colors.background, onBackground = colors.text,
        surface = colors.background, onSurface = colors.text,
        surfaceVariant = colors.raised, onSurfaceVariant = colors.secondary,
        surfaceContainerLow = colors.card, surfaceContainerHigh = colors.card,
        outline = colors.outline, outlineVariant = colors.hairline, error = colors.destructive,
    )
    CompositionLocalProvider(
        LocalMicColors provides colors,
        LocalMicType provides MicType(font),
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(colorScheme = material, content = content)
    }
}
