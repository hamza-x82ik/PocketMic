import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.Navigator
import io.github.hamzax82ik.pocketmic.ui.PhoneScreens
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.Sheet
import java.io.File
import org.jetbrains.skia.EncodedImageFormat

private const val STEP_MS = 20

/** Saves every movement of the phone screens in steps of 20 ms, on a clock that only moves when it is told to. */
fun main(args: Array<String>) {
    val folder = File(args[0], "motion").apply { deleteRecursively(); mkdirs() }

    /** [prepare] is shown at rest first, then [before] is done and may finish. [change] starts the movement. */
    fun film(name: String, lengthMs: Int, still: Boolean = false, prepare: SampleBackend.(Navigator) -> Unit = { }, before: Film.() -> Unit = { }, change: Film.() -> Unit) {
        val app = SampleBackend().apply { sampleLevel = { -21f } }
        val nav = Navigator(app)
        app.prepare(nav)
        val scene = ImageComposeScene(360, 800, Density(1f)) {
            PocketMicTheme(true, still, roboto) { PhoneScreens(app, nav, statusBar) }
        }
        var ms = 0L
        fun settle() = repeat(60) { scene.render(ms * 1_000_000); ms += STEP_MS }
        val film = Film(app, nav, scene)
        settle()
        film.before()
        settle()
        film.change()
        for (at in 0..lengthMs step STEP_MS) {
            val image = scene.render(ms * 1_000_000)
            File(folder, "$name ${"%03d".format(at)}.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            ms += STEP_MS
        }
        scene.close()
    }
    film("ready-live", 460) { app.state = SessionState.Live("HP ZBook") }
    film("live-muted", 460, prepare = { state = SessionState.Live("HP ZBook") }) { app.mute() }
    film("press", 240) { finger(PointerEventType.Press) }
    film("release", 240, before = { finger(PointerEventType.Press) }) { finger(PointerEventType.Release) }
    film("panel", 480) { nav.sheet = Sheet.Sensitivity }
    film("switch", 340, prepare = { it.sheet = Sheet.Sensitivity }) { app.reduceNoise = false }
    film("no-animations", 0, still = true) { app.state = SessionState.Live("HP ZBook"); nav.sheet = Sheet.Sensitivity }
    // The window of TryIt.kt on a small screen, to see that everything fits.
    ImageComposeScene(700, 700, Density(1f)) { TryIt() }.apply {
        repeat(5) { render(it * 20_000_000L) }
        File(folder, "try-it.png").writeBytes(render(100_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        close()
    }
    println("Saved ${folder.list()!!.size} steps in $folder")
}

private class Film(val app: SampleBackend, val nav: Navigator, val scene: ImageComposeScene) {
    /** On the Start button. */
    fun finger(type: PointerEventType) = scene.sendPointerEvent(type, Offset(180f, 752f))
}
