import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.singleWindowApplication
import androidx.compose.ui.window.WindowState
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.Navigator
import io.github.hamzax82ik.pocketmic.ui.PhoneScreens
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.noLockScreenControls

/** The real phone screens in a window, to click and to watch. The microphone and the laptop are made up. */
fun main() = singleWindowApplication(WindowState(size = DpSize(700.dp, 880.dp)), title = "PocketMic phone screens (sample data)") {
    val scope = rememberCoroutineScope()
    val app = remember { SampleBackend(scope) }
    val nav = remember { Navigator(app) }
    var dark by remember { mutableStateOf(true) }
    var still by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxSize().background(Color(0xFF3A3A3D)).padding(20.dp), Arrangement.spacedBy(24.dp)) {
        Box(Modifier.size(360.dp, 800.dp).clip(RoundedCornerShape(28.dp))) {
            PocketMicTheme(dark, still, roboto) { PhoneScreens(app, nav, statusBar) }
        }
        Column(Modifier.width(250.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Text("Click in the phone like on a real one. This is a demo: no microphone is used.", color = Color.White, fontSize = 14.sp)
            Text("Pretend that", color = Color.White, fontWeight = FontWeight.Bold)
            Tool("the connection is lost") {
                if (app.inSession) { app.state = SessionState.Reconnecting(""); app.after(6000) { app.end(SessionState.Stopped("", "gave_up")) } }
            }
            Tool("the connection is back") { if (app.inSession) { app.after(0) { }; app.silenced = false; app.connected() } }
            Tool("a phone call takes the mic") { if (app.inSession) { app.connected(); app.silenced = true } }
            Tool("the laptop ends the session") { if (app.inSession) app.end(SessionState.Stopped("", "stopped_by_laptop")) }
            Tool("notifications are blocked: ${if (app.warning != null) "yes" else "no"}") {
                app.warning = if (app.warning == null) noLockScreenControls else null
            }
            Tool("the phone is not paired") { app.stop(); app.laptop = null; nav.back() }
            Text("Look", color = Color.White, fontWeight = FontWeight.Bold)
            Tool(if (dark) "Use light theme" else "Use dark theme") { dark = !dark }
            Tool(if (still) "Turn animations on" else "Remove animations") { still = !still }
            Tool("Back button of the phone") { if (nav.canGoBack) nav.back() }
        }
    }
}

@Composable
private fun Tool(label: String, onClick: () -> Unit) = Text(
    label, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF55555A)).clickable(onClick = onClick).padding(10.dp),
    color = Color.White, fontSize = 14.sp,
)
