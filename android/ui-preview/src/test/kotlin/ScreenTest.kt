import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.Navigator
import io.github.hamzax82ik.pocketmic.ui.Page
import io.github.hamzax82ik.pocketmic.ui.PhoneScreens
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.Sheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Taps the real screens. Behind them is sample data instead of a microphone. */
class ScreenTest {
    private val app = SampleBackend().apply { sampleLevel = { -60f } }
    private val nav = Navigator(app)
    private var ms = 0L
    private val scene = ImageComposeScene(360, 800, Density(1f)) {
        PocketMicTheme(true, false, roboto) { PhoneScreens(app, nav, statusBar) }
    }

    private fun draw(times: Int = 1) = repeat(times) { scene.render(ms * 1_000_000); ms += 16 }

    private fun tap(x: Int, y: Int = 752) {
        scene.sendPointerEvent(PointerEventType.Press, Offset(x.toFloat(), y.toFloat()), timeMillis = ms)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x.toFloat(), y.toFloat()), timeMillis = ms)
    }

    @Test
    fun muteWorksOneFrameAfterStart() {
        draw(5)
        tap(180)
        draw()
        assertEquals(SessionState.Connecting, app.state)
        tap(100)
        draw()
        assertTrue(app.muted)
        app.connected()
        assertTrue("The connection must keep the mute", app.state is SessionState.Muted)
    }

    @Test
    fun twoMuteTapsBeforeTheScreenChangedStayMuted() {
        app.state = SessionState.Live("HP ZBook")
        draw(5)
        tap(100)
        tap(100)
        draw()
        assertTrue(app.muted)
    }

    @Test
    fun stopWorksInEverySessionState() {
        for (state in listOf(SessionState.Connecting, SessionState.Live("HP"), SessionState.Muted("HP"), SessionState.Reconnecting("x"))) {
            app.state = state
            draw(3)
            tap(300)
            draw()
            assertEquals("$state", SessionState.Stopped(null), app.state)
        }
    }

    @Test
    fun backClosesOneThingAtATime() {
        nav.sheet = Sheet.Address
        nav.back()
        assertEquals(Sheet.Connection, nav.sheet)
        nav.back()
        assertEquals(null, nav.sheet)
        assertFalse(nav.canGoBack)
        nav.page = Page.Scan
        nav.back()
        assertEquals(Page.Main, nav.page)
    }
}
