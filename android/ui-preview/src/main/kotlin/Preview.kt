import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.hamzax82ik.pocketmic.ui.HomeActions
import io.github.hamzax82ik.pocketmic.ui.HomeFacts
import io.github.hamzax82ik.pocketmic.ui.HomeScreen
import io.github.hamzax82ik.pocketmic.ui.HomeState
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat

/** Roboto is the font of Android. Without this file the pictures use the font of the computer. */
private val roboto: FontFamily = File("ui-preview/fonts/Roboto.ttf").takeIf { it.exists() }?.let { file ->
    FontFamily(listOf(FontWeight.Normal, FontWeight.SemiBold).map { weight ->
        Font(file, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    })
} ?: FontFamily.Default.also { println("Roboto was not found. The text looks different from a phone.") }

private val nothing = HomeActions({}, {}, {}, {}, {}, {})

/** 30 dp stand for the status bar of Android, which these pictures do not contain. */
private val statusBar = WindowInsets(top = 30.dp)

private class Look(val dark: Boolean = true, val width: Int = 360, val height: Int = 800, val text: Float = 1f)

/** Runs the screen for one simulated second, so that the meter shows a level and a peak. */
private fun picture(file: File, look: Look, content: @Composable () -> Unit) {
    val scene = ImageComposeScene(look.width, look.height, Density(1f, look.text)) {
        PocketMicTheme(look.dark, font = roboto) { content() }
    }
    var image = scene.render(0)
    for (ms in 20L..1000L step 20) image = scene.render(ms * 1_000_000)
    file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}

private fun home(state: HomeState, laptop: String = "HP ZBook"): @Composable () -> Unit = {
    // A sample level: one louder sound, then a steady one.
    var calls = 0
    HomeScreen(HomeFacts(state, laptop), { if (calls++ < 25) -19f else -21f }, nothing, statusBar)
}

fun main(args: Array<String>) {
    val folder = File(args[0]).apply { mkdirs() }
    val long = "Engineering HP ZBook Firefly 15 inch G8 Mobile Workstation"
    for (state in HomeState.entries) {
        picture(File(folder, "$state dark.png"), Look(), home(state))
        picture(File(folder, "$state light.png"), Look(dark = false), home(state))
        picture(File(folder, "$state 320x700 text 160.png"), Look(width = 320, height = 700, text = 1.6f), home(state, long))
        picture(File(folder, "$state 360x640.png"), Look(height = 640), home(state))
        picture(File(folder, "$state 412x915.png"), Look(width = 412, height = 915), home(state))
        picture(File(folder, "$state landscape.png"), Look(width = 800, height = 360), home(state))
    }
    println("Saved ${folder.list()!!.size} pictures in $folder")
}
