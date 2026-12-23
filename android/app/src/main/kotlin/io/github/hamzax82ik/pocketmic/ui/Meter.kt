package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * How a level meter moves: up at once, down with 24 dB per second. The peak line waits one
 * second and then falls with 40 dB per second. Knows nothing about drawing, so it can be tested.
 */
class MeterBallistics {
    var level = FLOOR
        private set
    var peak = FLOOR
        private set
    private var hold = 0f
    private var loud = 0f
    private var quiet = 0f
    private var silent = 0f

    /** Said after three seconds without anything louder. It comes from the measured level only. */
    val hint get() = when {
        silent > 3 -> "No sound picked up. Check nothing covers the mic."
        quiet > 3 -> "Quiet right now"
        else -> null
    }

    val nearClipping get() = level > NEAR_CLIPPING

    /** Stays true for 1.5 seconds, so the words "Too loud" do not flicker. */
    val tooLoud get() = loud > 0

    fun step(db: Float, seconds: Float) {
        if (db <= NOTHING) {
            // Nothing is being sent. Old speech must not stay on the screen.
            val waited = silent + seconds
            reset()
            quiet = waited
            silent = waited
            return
        }
        val target = db.coerceIn(FLOOR, 0f)
        level = if (target > level) target else maxOf(target, level - 24 * seconds)
        if (level >= peak) {
            peak = level
            hold = 1f
        } else {
            hold -= seconds
            if (hold < 0) peak = maxOf(FLOOR, peak - 40 * seconds)
        }
        loud = if (target > NEAR_CLIPPING) 1.5f else loud - seconds
        quiet = if (db > QUIET) 0f else quiet + seconds
        silent = if (db > SILENT) 0f else silent + seconds
    }

    fun reset() {
        level = FLOOR
        peak = FLOOR
        hold = 0f
        loud = 0f
        quiet = 0f
        silent = 0f
    }

    companion object {
        const val FLOOR = -60f
        const val NEAR_CLIPPING = -3f
        const val NOTHING = -90f
        private const val QUIET = -50f
        private const val SILENT = -80f

        /** -60 dB is an empty meter and 0 dB a full one. */
        fun fraction(db: Float) = ((db - FLOOR) / -FLOOR).coerceIn(0f, 1f)
    }
}

/** What the meter on the screen shows at this moment. */
class MeterState {
    var level by mutableFloatStateOf(0f)
        private set
    var peak by mutableFloatStateOf(0f)
        private set
    var nearClipping by mutableStateOf(false)
        private set
    var tooLoud by mutableStateOf(false)
        private set

    var hint by mutableStateOf<String?>(null)
        private set

    internal fun show(from: MeterBallistics) {
        level = MeterBallistics.fraction(from.level)
        peak = MeterBallistics.fraction(from.peak)
        nearClipping = from.nearClipping
        tooLoud = from.tooLoud
        hint = from.hint
    }
}

/**
 * Follows a level while [active] is true and is empty otherwise.
 * [levelDb] is asked for the real, measured value. Nothing here makes up a level.
 */
@Composable
fun rememberMeter(active: Boolean, levelDb: () -> Float): MeterState {
    val state = remember { MeterState() }
    val slow = LocalReducedMotion.current
    LaunchedEffect(active, slow, levelDb) {
        val meter = MeterBallistics()
        state.show(meter)
        if (!active) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            val seconds = (now - before) / 1e9f
            // With reduced motion the meter changes only twice a second.
            if (slow && seconds < 0.5f) return@withFrameNanos
            before = now
            meter.step(levelDb(), seconds)
            state.show(meter)
        }
    }
    return state
}

/** The microphone shape in the middle of the main screen. Its twelve slats are the level meter. */
@Composable
fun MicMeter(meter: MeterState, field: Field, litColor: Color, clipColor: Color, crossedOut: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.semantics { contentDescription = "Phone microphone level, minus 60 to 0 decibels" }) {
        val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(size.minDimension / 2))) }
        clipPath(shape) {
            slats(field.content.copy(alpha = 0.2f))
            clipRect(top = size.height * (1 - meter.level)) { slats(if (meter.nearClipping) clipColor else litColor) }
            if (meter.peak > 0.02f) {
                val line = 3.dp.toPx()
                drawRect(field.content, Offset(0f, size.height * (1 - meter.peak) - line), Size(size.width, line))
            }
        }
        if (crossedOut) {
            val from = slashPoint(0.06f, 0.14f)
            val to = slashPoint(0.94f, 0.86f)
            drawLine(field.background, from, to, 20.dp.toPx(), StrokeCap.Round)
            drawLine(field.content, from, to, 7.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** Twelve slats and eleven gaps fill the height exactly, whatever the height is. */
private fun DrawScope.slats(color: Color) {
    val slat = size.height * 0.06f
    val step = slat + size.height * 0.02545f
    for (i in 0 until 12) drawRect(color, Offset(0f, size.height - i * step - slat), Size(size.width, slat))
}

/** The line of "Muted" is a little longer than the shape: 20 dp on the sides, 4 dp above and below. */
private fun DrawScope.slashPoint(x: Float, y: Float): Offset {
    val side = 20.dp.toPx()
    val edge = 4.dp.toPx()
    return Offset(-side + x * (size.width + 2 * side), -edge + y * (size.height + 2 * edge))
}

/** The same meter as a long bar, for the Sensitivity panel. */
@Composable
fun BarMeter(meter: MeterState, modifier: Modifier = Modifier) {
    val colors = LocalMicColors.current
    Canvas(modifier.fillMaxWidth().height(14.dp).semantics { contentDescription = "Phone microphone level, minus 60 to 0 decibels" }) {
        val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(size.height / 2))) }
        fun bars(color: Color) {
            var x = 0f
            while (x < size.width) {
                drawRect(color, Offset(x, 0f), Size(7.dp.toPx(), size.height))
                x += 10.dp.toPx()
            }
        }
        clipPath(shape) {
            bars(colors.text.copy(alpha = 0.22f))
            clipRect(right = size.width * meter.level) { bars(if (meter.nearClipping) colors.warning else colors.signal) }
            val line = 3.dp.toPx()
            if (meter.peak > 0.02f) drawRect(colors.text, Offset(size.width * meter.peak - line, 0f), Size(line, size.height))
        }
    }
}
