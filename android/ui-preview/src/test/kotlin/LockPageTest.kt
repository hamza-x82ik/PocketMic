import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.hamzax82ik.pocketmic.ui.LockPage
import io.github.hamzax82ik.pocketmic.ui.MicIcons
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.SessionCard
import org.junit.Assert.assertEquals
import org.junit.Test

/** Taps the page of the lock screen at the places where the prototype has its buttons. */
class LockPageTest {
    private val pressed = mutableListOf<String>()
    private var card by mutableStateOf(SessionCard("Mic is live", "Sending to HP ZBook", muted = false))
    private var ms = 0L
    private val scene = ImageComposeScene(360, 800, Density(1f)) {
        PocketMicTheme(true, false, roboto) {
            LockPage(
                card, "21:14", "Wednesday 23 December", rememberVectorPainter(MicIcons.Mic), WindowInsets(top = 30.dp, bottom = 24.dp),
                { pressed += "Mute" }, { pressed += "Unmute" }, { pressed += "Stop" }, { pressed += "Unlock" },
            )
        }
    }

    private fun draw(times: Int = 1) = repeat(times) { scene.render(ms * 1_000_000); ms += 16 }

    private fun tap(x: Int, y: Int) {
        scene.sendPointerEvent(PointerEventType.Press, Offset(x.toFloat(), y.toFloat()), timeMillis = ms)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x.toFloat(), y.toFloat()), timeMillis = ms)
    }

    @Test
    fun theButtonsAreWhereThePrototypeHasThem() {
        draw(5)
        tap(72, 317)
        tap(190, 317)
        tap(180, 725)
        assertEquals(listOf("Mute", "Stop", "Unlock"), pressed)
    }

    @Test
    fun muteTappedTwiceNeverUnmutes() {
        draw(5)
        tap(72, 317)
        tap(72, 317)                                       // the page has not changed yet
        assertEquals(listOf("Mute", "Mute"), pressed)
        card = SessionCard("Muted", "No voice being sent. Mic still ready.", muted = true)
        draw(3)
        tap(72, 317)
        assertEquals("Unmute", pressed.last())
    }

    @Test
    fun nothingElseCanBePressed() {
        draw(5)
        for (x in 5 until 360 step 10) for (y in 5 until 800 step 10) {
            if (y in 290..345 || y in 690..760) continue   // the rows with the three buttons
            tap(x, y)
        }
        assertEquals(emptyList<String>(), pressed)
    }
}
