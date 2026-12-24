import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.Navigator
import io.github.hamzax82ik.pocketmic.ui.PhoneScreens
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mute, Unmute and Stop on small screens with large text: in one line, large enough and inside the screen. */
@OptIn(ExperimentalComposeUiApi::class)
class ButtonFitTest {
    private class Found(val label: String, val place: Rect, val words: Rect)

    private fun buttons(width: Int, height: Int, text: Float, dark: Boolean, muted: Boolean, picture: String?): List<Found> {
        val app = SampleBackend().apply {
            sampleLevel = { -20f }
            microphoneOn = true
            this.muted = muted
            state = if (muted) SessionState.Muted("HP ZBook") else SessionState.Live("HP ZBook")
        }
        val scene = ImageComposeScene(width, height, Density(1f, text)) {
            PocketMicTheme(dark, font = roboto) { PhoneScreens(app, Navigator(app), statusBar) }
        }
        var image = scene.render(0)
        repeat(24) { image = scene.render((it + 1) * 50_000_000L) }
        if (picture != null) File("build/buttons").apply { mkdirs() }.resolve(picture).writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        val nodes = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
        fun words(node: SemanticsNode): List<SemanticsNode> =
            (if (node.config.getOrNull(SemanticsProperties.Text) != null) listOf(node) else emptyList()) + node.children.flatMap(::words)
        val found = nodes.filter { it.config.getOrNull(SemanticsActions.OnClick) != null }.mapNotNull { button ->
            val label = words(button).singleOrNull() ?: return@mapNotNull null
            val name = label.config[SemanticsProperties.Text].joinToString("") { it.text }
            if (name !in listOf("Mute", "Stop", "Muted. Tap to unmute")) return@mapNotNull null
            Found(name, button.boundsInRoot, label.boundsInRoot)
        }
        scene.close()
        return found
    }

    private val sizes = listOf(280 to 653, 320 to 568, 320 to 700, 360 to 640, 360 to 800, 412 to 915, 568 to 320, 640 to 360, 915 to 412)

    @Test
    fun theButtonsFitOnEveryScreen() {
        for ((w, h) in sizes) for (text in listOf(1f, 1.3f, 1.6f, 2f)) for (dark in listOf(true, false)) {
            val stops = listOf(false, true).map { muted ->
                val where = "$w x $h, text $text, dark $dark, muted $muted"
                val found = buttons(w, h, text, dark, muted, "$w-$h-text$text-${if (dark) "dark" else "light"}-${if (muted) "muted" else "live"}.png")
                assertEquals(where, listOf(if (muted) "Muted. Tap to unmute" else "Mute", "Stop"), found.map { it.label })
                for (b in found) {
                    assertTrue("$where: ${b.label} is too low: ${b.place}", b.place.height >= 64f)
                    // "Stop" always has one line. A broken word would be twice as high.
                    assertEquals("$where: lines of ${b.label}", found.last().words.height, b.words.height, 1f)
                    assertTrue("$where: the word ${b.label} leaves its button", b.words.left >= b.place.left + 11 && b.words.right <= b.place.right - 11)
                    assertTrue("$where: ${b.label} is too narrow: ${b.place}", b.place.width >= 48f)
                    assertTrue("$where: ${b.label} leaves the screen: ${b.place}", b.place.left >= 0 && b.place.right <= w && b.place.bottom <= h)
                }
                assertTrue("$where: the buttons touch", found[0].place.right + 8 <= found[1].place.left || found[0].place.bottom + 8 <= found[1].place.top)
                found[1].place
            }
            assertEquals("Stop moves when the user mutes: $w x $h, text $text", stops[0], stops[1])
        }
    }
}
