import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.BluetoothChoice
import io.github.hamzax82ik.pocketmic.ui.HomeFacts
import io.github.hamzax82ik.pocketmic.ui.LinkReadings
import io.github.hamzax82ik.pocketmic.ui.PhoneBackend
import io.github.hamzax82ik.pocketmic.ui.ScanProblem
import io.github.hamzax82ik.pocketmic.ui.Warning
import io.github.hamzax82ik.pocketmic.ui.homeFacts
import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pretends to be the phone. There is no microphone, no network and no laptop: every value is made up.
 * Only the programs in this folder use it. It is not in the app.
 *
 * @param time runs the waiting times. Without it, everything stays as it was set, for pictures.
 */
class SampleBackend(private val time: CoroutineScope? = null, paired: Boolean = true) : PhoneBackend {
    override var laptop by mutableStateOf(if (paired) "HP ZBook" else null)
    var state: SessionState by mutableStateOf(SessionState.Stopped(null))
    var muted by mutableStateOf(false)
    var silenced by mutableStateOf(false)
    var microphoneOn by mutableStateOf(false)
    var released by mutableStateOf(true)
    var warning by mutableStateOf<Warning?>(null)
    var canStart by mutableStateOf(true)
    /** A made-up level for pictures and for the try-out. */
    var sampleLevel: () -> Float = { speech(System.nanoTime() / 1e9) }

    /** Shows something the real app cannot know yet. */
    var instead by mutableStateOf<HomeFacts?>(null)

    override val facts get() = instead
        ?: homeFacts(state, muted, silenced, microphoneOn, released, laptop.orEmpty(), bluetooth, gainDb, warning, canStart)
    override val inSession get() = state !is SessionState.Stopped
    override fun level() = sampleLevel() + gainDb

    private var running: Job? = null
    fun after(ms: Long, what: () -> Unit) {
        running?.cancel()
        running = time?.launch { delay(ms); what() }
    }

    override fun start(nearbyDenied: () -> Unit) {
        muted = false
        silenced = false
        released = true
        state = SessionState.Connecting
        after(500) {
            microphoneOn = true
            after(900) { connected() }
        }
    }
    fun connected() { state = if (muted) SessionState.Muted("HP ZBook") else SessionState.Live("HP ZBook") }
    override fun mute() { muted = true; if (state is SessionState.Live) connected() }
    override fun unmute() { muted = false; if (state is SessionState.Muted) connected() }
    override fun stop() = end(SessionState.Stopped(null))
    fun end(how: SessionState.Stopped) {
        state = how
        muted = false
        silenced = false
        microphoneOn = false
        released = time == null
        after(3500) { released = true }
    }

    override var gainDb by mutableIntStateOf(0)
    override var reduceNoise by mutableStateOf(true)
    override var bluetooth by mutableStateOf(false)
    override var highQuality by mutableStateOf(false)
    override var address by mutableStateOf("192.0.2.24")
    override val addressPort = 48010
    override var chosenLaptop by mutableStateOf<String?>(null)
    override fun readings() = if (state is SessionState.Live || state is SessionState.Muted) LinkReadings(9, 0, 1) else null
    override fun saveAddress(address: String) { this.address = address }
    override fun forget() { laptop = null }

    override fun openAppSettings() = println("The app would open the Android settings of PocketMic.")
    override fun openNotificationSettings() = println("The app would open the Android notification settings.")
    override fun openBluetoothSettings() = println("The app would open the Android Bluetooth settings.")

    override fun withNearbyDevices(denied: () -> Unit, granted: () -> Unit) = granted()
    override var bluetoothOn by mutableStateOf(true)
    override var pairedDevices by mutableStateOf(listOf(BluetoothChoice("HP ZBook", "1", true), BluetoothChoice("Car audio", "2", false)))
    override fun chooseLaptop(address: String) { chosenLaptop = pairedDevices.first { it.address == address }.name }

    override var cameraAllowed by mutableStateOf(false)
    override fun askForCamera(answer: (Boolean) -> Unit) { cameraAllowed = true; answer(true) }
    override var pairOverBluetooth by mutableStateOf(false)
    override var busy by mutableStateOf(false)
    override var pairings by mutableIntStateOf(0)
    override var scanProblem by mutableStateOf<ScanProblem?>(null)
    override fun scanAgain() { scanProblem = null }

    @Composable override fun Camera() {
        Box(Modifier.fillMaxSize().background(Color(0xFF101012)).clickable(time != null) { finishPairing() }, Alignment.Center) {
            if (time != null) Text("No camera here.\nClick to pretend a scan.", color = Color.White)
        }
    }

    private fun finishPairing() {
        busy = true
        after(1200) {
            busy = false
            typing = false
            fingerprint = null
            code = ""
            laptop = "HP ZBook"
            pairings++
        }
    }

    override var typing by mutableStateOf(false)
    override var host by mutableStateOf("")
    override var port by mutableStateOf("48010")
    override var code by mutableStateOf("")
    override val canLookUp get() = host.isNotEmpty() && port.isNotEmpty()
    override var fingerprint by mutableStateOf<List<String>?>(null)
    override var pairingError by mutableStateOf<String?>(null)
    override fun lookUp() {
        busy = true
        after(900) { busy = false; fingerprint = SAMPLE_PRINT }
    }
    override fun pairWithCode() = finishPairing()
    override fun cancelTyping() { typing = false; fingerprint = null; code = ""; pairingError = null }

    @Composable override fun Logo() {
        // The supplied logo. The app draws the same one from its own icon files.
        Image(logo, null, Modifier.size(60.dp))
    }
}

private val logo by lazy {
    val file = File("../windows/PocketMic.App/Icons").listFiles()!!.first { it.name == "PocketMic.ico" }
    org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
}

val SAMPLE_PRINT = "3F9A 12C4 77E0 B58D 04AF 6E21 D93B 58C7 A1F6 2D80 9BE4 47C3 E05A 81D2 36BF C94E".split(' ')

/** Sounds a little like somebody who talks in sentences. */
private fun speech(t: Double): Float {
    val sentence = if (t % 5.2 < 3.9) 1.0 else 0.0
    val words = abs(sin(t * 5.1) * sin(t * 1.7 + 1))
    return (-52 + sentence * (18 + 20 * words)).toFloat()
}
