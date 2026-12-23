import io.github.hamzax82ik.pocketmic.ui.MeterBallistics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterBallisticsTest {
    private val meter = MeterBallistics()

    private fun run(db: Float, seconds: Float) = repeat((seconds * 100).toInt()) { meter.step(db, 0.01f) }

    @Test
    fun risesAtOnceAndFallsWith24DbPerSecond() {
        meter.step(-10f, 0.01f)
        assertEquals(-10f, meter.level, 0f)
        run(-60f, 1f)
        assertEquals(-34f, meter.level, 0.1f)
    }

    @Test
    fun thePeakWaitsOneSecondAndThenFallsWith40DbPerSecond() {
        meter.step(-10f, 0.01f)
        run(-60f, 0.95f)
        assertEquals(-10f, meter.peak, 0f)
        run(-60f, 0.55f)
        assertEquals(-30f, meter.peak, 1f)
    }

    @Test
    fun nothingIsShownOnceNothingIsSent() {
        meter.step(-1f, 0.01f)
        meter.step(-100f, 0.01f)
        assertEquals(MeterBallistics.FLOOR, meter.level, 0f)
        assertEquals(MeterBallistics.FLOOR, meter.peak, 0f)
        assertFalse(meter.tooLoud)
    }

    @Test
    fun tooLoudStaysForOneAndAHalfSeconds() {
        meter.step(-2f, 0.01f)
        assertTrue(meter.nearClipping)
        run(-30f, 1.4f)
        assertFalse(meter.nearClipping)
        assertTrue(meter.tooLoud)
        run(-30f, 0.2f)
        assertFalse(meter.tooLoud)
    }

    @Test
    fun minus60IsEmptyAndZeroIsFull() {
        assertEquals(0f, MeterBallistics.fraction(-75f), 0f)
        assertEquals(0.5f, MeterBallistics.fraction(-30f), 0.001f)
        assertEquals(1f, MeterBallistics.fraction(3f), 0f)
    }
}
