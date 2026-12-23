package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The icons of the design: a 24 px grid, lines of 2 px with round ends. Always next to a label. */
object MicIcons {
    val Mic = icon("M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3z M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21")
    val MicOff = icon(
        "M9 9V6a3 3 0 0 1 6 0v5M9.6 12.6A3 3 0 0 0 12 14M5.5 11a6.5 6.5 0 0 0 10 5.5" +
            "M18.5 11a6.4 6.4 0 0 1-.7 2.9M12 17.5V21M4 3l16 18",
    )
    val Stop = icon(roundedBox(6f, 6f, 12f, 12f, 2f), filled = true)
    val Laptop = icon(roundedBox(4f, 5f, 16f, 11f, 1.5f) + "M2 19.5h20")
    val Wifi = icon("M3 9.5a13 13 0 0 1 18 0M6.3 13a8 8 0 0 1 11.4 0M9.5 16.5a3.6 3.6 0 0 1 5 0" + circle(12f, 19.5f, .6f))
    val Bluetooth = icon("M6.5 7.5l11 9L12 21V3l5.5 4.5-11 9")
    val Forward = icon("M9 5l7 7-7 7")
    val Back = icon("M15 5l-7 7 7 7")
    val Close = icon("M6 6l12 12M18 6L6 18")
    val Warning = icon("M12 4L2.8 20h18.4zM12 10v4.5M12 17.4v.1")
    val Bell = icon("M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 21h4")
    val Lock = icon(roundedBox(5f, 11f, 14f, 9f, 2f) + "M8 11V8a4 4 0 0 1 8 0v3")

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun roundedBox(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${2 * r - w}" +
            "a$r $r 0 0 1 ${-r} ${-r}v${2 * r - h}a$r $r 0 0 1 $r ${-r}z"

    // The black is only a placeholder. Icon() paints everything in its tint.
    private fun icon(path: String, filled: Boolean = false): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                addPathNodes(path),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()
}
