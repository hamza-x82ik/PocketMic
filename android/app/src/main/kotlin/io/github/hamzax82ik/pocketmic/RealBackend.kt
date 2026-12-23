package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.journeyapps.barcodescanner.Size
import io.github.hamzax82ik.pocketmic.core.AuthInfo
import io.github.hamzax82ik.pocketmic.core.Fingerprint
import io.github.hamzax82ik.pocketmic.core.PairingOffer
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.core.TcpConnector
import io.github.hamzax82ik.pocketmic.ui.BluetoothChoice
import io.github.hamzax82ik.pocketmic.ui.LinkReadings
import io.github.hamzax82ik.pocketmic.ui.PhoneBackend
import io.github.hamzax82ik.pocketmic.ui.ScanProblem
import io.github.hamzax82ik.pocketmic.ui.homeFacts
import io.github.hamzax82ik.pocketmic.ui.microphoneOff
import io.github.hamzax82ik.pocketmic.ui.noLaptopChosen
import io.github.hamzax82ik.pocketmic.ui.noLockScreenControls
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * After a session, Android may need up to 3 seconds to give the microphone back. MicService reports it
 * if that fails. Until this time is over, the screen must not claim that the microphone is off.
 * It belongs to the whole process, because the screen may be closed and opened again in between.
 */
private object MicrophoneReleased {
    private const val REPORT_TIME_MS = 3500L
    private val mutable = MutableStateFlow(true)
    val state: StateFlow<Boolean> = mutable

    init {
        CoroutineScope(Dispatchers.Main.immediate).launch {
            MicService.state.collectLatest {
                if (it !is SessionState.Stopped) mutable.value = false
                else if (!mutable.value) {
                    delay(REPORT_TIME_MS)
                    mutable.value = true
                }
            }
        }
    }
}

/** Connects the screens to the microphone service, the stored settings and the pairing. */
internal class RealBackend(private val context: Context, private val pairing: PairingModel) : PhoneBackend {
    private val store = PairingStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Copies of what the service reports, so that the screen is drawn again when they change.
    private var state by mutableStateOf(MicService.state.value)
    private var muted by mutableStateOf(MicService.muted.value)
    private var silenced by mutableStateOf(MicService.silenced.value)
    private var released by mutableStateOf(MicrophoneReleased.state.value)

    /** True as soon as the microphone has really delivered sound in this session. */
    private var microphoneOn by mutableStateOf(false)

    private var stored by mutableStateOf(store.load())

    /** Changes when the user comes back, for example from the settings of Android. */
    private var returns by mutableIntStateOf(0)
    private var visible by mutableStateOf(false)

    init {
        scope.launch { MicService.state.collect { state = it; if (it is SessionState.Stopped) microphoneOn = false } }
        scope.launch { MicService.muted.collect { muted = it } }
        scope.launch { MicService.silenced.collect { silenced = it } }
        scope.launch { MicService.levelDb.collect { if (it > NO_SOUND && state !is SessionState.Stopped) microphoneOn = true } }
        scope.launch { MicrophoneReleased.state.collect { released = it } }
    }

    fun close() = scope.cancel()

    fun returned() {
        returns++
        visible = true
        if (!inSession) stored = store.load()
        if (granted(Manifest.permission.RECORD_AUDIO)) { microphoneDenied = false; microphoneBlocked = false }
    }

    fun left() { visible = false }

    // ---------- Permissions ----------

    /** Opens Android's question. Set by the activity. */
    var ask: (Array<String>) -> Unit = {}
    private var afterAnswer: () -> Unit = {}
    private var microphoneDenied by mutableStateOf(false)

    /** Denied, and Android does not ask anymore. Only its settings can change that. */
    private var microphoneBlocked by mutableStateOf(false)

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun withPermissions(needed: List<String>, then: () -> Unit) {
        if (needed.all(::granted)) return then()
        afterAnswer = then
        ask(needed.toTypedArray())
    }

    fun answered(mayAskAgain: Boolean) {
        val then = afterAnswer
        afterAnswer = {}
        then()
        // Closing the question without an answer looks like "do not ask again". So it takes two refusals.
        microphoneBlocked = microphoneDenied && deniedBefore && !mayAskAgain
        deniedBefore = microphoneDenied
    }
    private var deniedBefore = false

    // ---------- The microphone ----------

    override val laptop get() = stored?.name
    override val inSession get() = state !is SessionState.Stopped
    override fun level() = MicService.levelDb.value

    override val facts get() = homeFacts(
        state, muted, silenced, microphoneOn, released, stored?.name.orEmpty(), bluetooth, gainDb, warning(), canStart = !microphoneBlocked,
    )

    private fun warning() = returns.let {                    // read again after every return to the app
        val microphone = granted(Manifest.permission.RECORD_AUDIO)
        when {
            microphoneDenied && !microphone -> microphoneOff
            bluetooth && stored != null && stored?.bluetoothAddress == null -> noLaptopChosen(stored!!.name)
            // Before the first Start, Android has not asked for either of them.
            microphone && !MicService.canShowControls(context) -> noLockScreenControls
            else -> null
        }
    }

    override fun start(nearbyDenied: () -> Unit) {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (bluetooth) addAll(nearby)
        }
        withPermissions(needed) {
            microphoneDenied = !granted(Manifest.permission.RECORD_AUDIO)
            when {
                microphoneDenied -> Unit                     // the warning explains it
                bluetooth && !nearby.all(::granted) -> nearbyDenied()
                else -> MicService.start(context)
            }
        }
    }

    override fun mute() = MicService.setMuted(context, true)
    override fun unmute() = MicService.setMuted(context, false)
    override fun stop() = MicService.stop(context)

    // ---------- Settings ----------

    private var gain by mutableIntStateOf(store.gainDb.roundToInt())
    override var gainDb: Int
        get() = gain
        set(value) { gain = value; store.gainDb = value.toFloat(); MicService.setGain(value.toFloat()) }

    private var noise by mutableStateOf(store.noiseSuppression)
    override var reduceNoise: Boolean
        get() = noise
        set(value) { noise = value; store.noiseSuppression = value }

    private var transport by mutableStateOf(store.transport)
    override var bluetooth: Boolean
        get() = transport == Transport.BLUETOOTH
        set(value) { transport = if (value) Transport.BLUETOOTH else Transport.WIFI; store.transport = transport }

    private var quality by mutableStateOf(store.highQualityBluetooth)
    override var highQuality: Boolean
        get() = quality
        set(value) { quality = value; store.highQualityBluetooth = value }

    override val address get() = stored?.hosts?.firstOrNull().orEmpty()
    override val addressPort get() = stored?.port ?: 0
    override val chosenLaptop get() = stored?.bluetoothAddress?.let { chosen -> pairedDevices.firstOrNull { it.address == chosen }?.name ?: stored?.name }

    override fun readings() = MicService.stats
        ?.takeIf { state is SessionState.Live || state is SessionState.Muted }
        ?.let { LinkReadings(it.roundTripMs.roundToInt(), it.framesDropped, it.connections) }

    override fun saveAddress(address: String) {
        store.rememberAddress(address, addressPort)
        stored = store.load()
    }

    override fun forget() {
        store.forget()
        stored = store.load()
    }

    private fun open(action: String, change: Intent.() -> Unit = {}) =
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply(change))

    override fun openAppSettings() =
        open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) { data = Uri.fromParts("package", context.packageName, null) }
    override fun openNotificationSettings() =
        open(Settings.ACTION_APP_NOTIFICATION_SETTINGS) { putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName) }
    override fun openBluetoothSettings() = open(Settings.ACTION_BLUETOOTH_SETTINGS)

    // ---------- Bluetooth ----------

    private val nearby = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()

    override fun withNearbyDevices(denied: () -> Unit, granted: () -> Unit) =
        withPermissions(nearby) { if (nearby.all(::granted)) granted() else denied() }

    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    override val bluetoothOn get() = returns.let { adapter?.isEnabled == true }
    override val pairedDevices get() = returns.let {
        BluetoothConnector.pairedDevices(context).map { (name, address) -> BluetoothChoice(name, address, isComputer(address)) }
    }

    @SuppressLint("MissingPermission")                       // a refusal is handled below
    private fun isComputer(address: String) = try {
        adapter?.getRemoteDevice(address)?.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
    } catch (_: SecurityException) {
        false
    }

    override fun chooseLaptop(address: String) {
        store.setBluetoothAddress(address)
        stored = store.load()
    }

    // ---------- Pairing ----------

    override val cameraAllowed get() = returns.let { granted(Manifest.permission.CAMERA) }
    override fun askForCamera(answer: (Boolean) -> Unit) =
        withPermissions(listOf(Manifest.permission.CAMERA)) { answer(granted(Manifest.permission.CAMERA)) }

    override var pairOverBluetooth by pairing::overBluetooth
    override val busy get() = pairing.busy
    override var pairings by mutableIntStateOf(0)
        private set

    init {
        // First load the new pairing, then tell the screen.
        scope.launch {
            snapshotFlow { pairing.paired }.drop(1).collect {
                stored = store.load()
                transport = store.transport
                pairings++
            }
        }
    }

    private var wrongCode by mutableStateOf<ScanProblem?>(null)
    override val scanProblem get() = wrongCode ?: pairing.error?.let { ScanProblem("Pairing didn\u2019t work", it) }
    override fun scanAgain() {
        wrongCode = null
        pairing.error = null
    }

    private fun scanned(text: String) {
        val offer = PairingOffer.parse(text)
        when {
            offer == null -> wrongCode = ScanProblem("That isn\u2019t a PocketMic code", "Scan the code in the Pair phone window on your laptop.")
            pairOverBluetooth && offer.bluetoothAddress == null -> wrongCode = ScanProblem(
                "No Bluetooth on the laptop", "Turn on Bluetooth in Windows, choose New code, then scan again.",
            )
            else -> pair(offer.hosts, offer.port, offer.fingerprint, AuthInfo("token", offer.token), offer.bluetoothAddress)
        }
    }

    private fun pair(hosts: List<String>, port: Int, print: ByteArray, auth: AuthInfo, bluetoothAddress: String?) {
        val transport = if (pairOverBluetooth && bluetoothAddress != null) Transport.BLUETOOTH else Transport.WIFI
        val connector = if (transport == Transport.BLUETOOTH) BluetoothConnector(context, bluetoothAddress!!) else TcpConnector(hosts, port)
        pairing.pair(store, connector, print, auth, transport, hosts, port, bluetoothAddress)
    }

    @Composable override fun Camera() = AndroidView(
        factory = {
            BarcodeView(it).apply {
                val side = (218 * resources.displayMetrics.density).roundToInt()
                framingRectSize = Size(side, side)            // only the area inside the white frame is read
                setUseTextureView(true)                       // so that the round corners are kept
                decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
                decodeSingle { result -> scanned(result.text) }
            }
        },
        modifier = Modifier.fillMaxSize(),
        // The camera is only in use while this picture is visible.
        update = { if (visible) it.resume() else it.pause() },
        onRelease = { it.pause() },
    )

    override var typing: Boolean
        get() = pairing.manual
        set(value) { pairing.manual = value; pairing.error = null }
    override var host: String
        get() = pairing.host
        set(value) { pairing.host = value.trim() }
    override var port: String
        get() = pairing.port
        set(value) { pairing.port = value.filter(Char::isDigit).take(5) }
    override var code: String
        get() = pairing.code
        set(value) { pairing.code = value.filter(Char::isDigit).take(6) }

    private val portNumber get() = pairing.port.toIntOrNull()?.takeIf { it in 1..65535 }
    override val canLookUp get() = pairing.host.isNotEmpty() && portNumber != null
    override val fingerprint get() = pairing.fingerprint?.takeIf { portNumber != null }?.let { Fingerprint.format(it).split(' ') }
    override val pairingError get() = pairing.error
    override fun lookUp() = pairing.lookUp(TcpConnector(listOf(pairing.host), portNumber!!))
    override fun pairWithCode() {
        pair(listOf(pairing.host), portNumber!!, pairing.fingerprint!!, AuthInfo("code", pairing.code), null)
        pairing.code = ""
    }
    override fun cancelTyping() {
        pairing.fingerprint = null
        pairing.code = ""
        typing = false
    }

    // ---------- The logo ----------

    @Composable override fun Logo() {
        // The two layers of the app icon. Android shows the middle two thirds of them.
        val layers = remember { listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).mapNotNull(context::getDrawable) }
        Canvas(Modifier.size(60.dp).clip(RoundedCornerShape(16.dp))) {
            val out = (size.width / 4).roundToInt()
            val side = size.width.roundToInt()
            for (layer in layers) {
                layer.setBounds(-out, -out, side + out, side + out)
                drawIntoCanvas { layer.draw(it.nativeCanvas) }
            }
        }
    }

    private companion object {
        /** The service reports this level while no sound arrives from the microphone. */
        const val NO_SOUND = -100f
    }
}
