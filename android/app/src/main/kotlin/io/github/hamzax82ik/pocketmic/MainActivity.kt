package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.hamzax82ik.pocketmic.core.AuthInfo
import io.github.hamzax82ik.pocketmic.core.DEFAULT_PORT
import io.github.hamzax82ik.pocketmic.core.Fingerprint
import io.github.hamzax82ik.pocketmic.core.PairResult
import io.github.hamzax82ik.pocketmic.core.PairingOffer
import io.github.hamzax82ik.pocketmic.core.PinnedTls
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.core.TcpConnector
import io.github.hamzax82ik.pocketmic.core.pairOnce
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) {
                darkColorScheme(primary = Color(0xFF7FD1CC), onPrimary = Color(0xFF00302E), error = Color(0xFFFFB4A9))
            } else {
                lightColorScheme(primary = Color(0xFF0F5C5C), onPrimary = Color.White, error = Color(0xFFB3261E))
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) { App(remember { PairingStore(this) }) }
            }
        }
    }
}

@Composable
private fun App(store: PairingStore) {
    var laptop by remember { mutableStateOf(store.load()) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("PocketMic", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            when (val current = laptop) {
                null -> PairingScreen(store) { laptop = store.load() }
                else -> MicScreen(store, current, onChanged = { laptop = store.load() })
            }
        }
    }
}

// ---------- Main screen ----------

@Composable
private fun MicScreen(store: PairingStore, laptop: PairedLaptop, onChanged: () -> Unit) {
    val context = LocalContext.current
    val state by MicService.state.collectAsState()
    val muted by MicService.muted.collectAsState()
    val silenced by MicService.silenced.collectAsState()
    var transport by remember { mutableStateOf(store.transport) }
    var permissionProblem by remember { mutableStateOf<String?>(null) }
    val running = state !is SessionState.Stopped

    fun neededPermissions() = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 31 && transport == Transport.BLUETOOTH) add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    fun startOrExplain() {
        permissionProblem = when {
            !granted(Manifest.permission.RECORD_AUDIO) -> "PocketMic needs the microphone permission to work."
            Build.VERSION.SDK_INT >= 31 && transport == Transport.BLUETOOTH && !granted(Manifest.permission.BLUETOOTH_CONNECT) ->
                "Bluetooth mode needs the Nearby devices permission."
            else -> null
        }
        if (permissionProblem == null) MicService.start(context)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { startOrExplain() }

    StatusCard(state, muted, silenced, laptop.name)
    if (running) LevelMeter()

    if (running) {
        Button(
            onClick = { MicService.toggleMute(context) },
            modifier = Modifier.fillMaxWidth().height(72.dp),
            colors = if (muted) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
        ) {
            Icon(painterResource(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic), null, Modifier.size(28.dp))
            Text(if (muted) "  Muted. Tap to unmute" else "  Mute", style = MaterialTheme.typography.titleMedium)
        }
        OutlinedButton(onClick = { MicService.stop(context) }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Stop") }
    } else {
        Button(
            onClick = { if (neededPermissions().all(::granted)) startOrExplain() else ask.launch(neededPermissions().toTypedArray()) },
            modifier = Modifier.fillMaxWidth().height(72.dp),
        ) {
            Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(28.dp))
            Text("  Start", style = MaterialTheme.typography.titleMedium)
        }
    }

    permissionProblem?.let { problem ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(problem)
                TextButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }) { Text("Open app settings") }
            }
        }
    }

    SettingsCard(store, laptop, running, transport, { transport = it; store.transport = it }, onChanged)
    if (running) StatsLine()
}

@Composable
private fun StatusCard(state: SessionState, muted: Boolean, silenced: Boolean, laptopName: String) {
    val (title, detail) = when (state) {
        is SessionState.Connecting -> "Connecting" to "Looking for $laptopName"
        is SessionState.Live ->
            if (silenced) "Interrupted" to "Another app or a call is using the microphone"
            else if (muted) "Muted" to "Connected to ${state.receiverName}"
            else "Live" to "${state.receiverName} can hear you"
        is SessionState.Muted -> "Muted" to "Connected to ${state.receiverName}"
        is SessionState.Reconnecting -> "Reconnecting" to state.reason
        is SessionState.Stopped -> "Stopped" to (state.error ?: "The microphone is off. Paired with $laptopName")
    }
    val color = when {
        state is SessionState.Live && !muted && !silenced -> Color(0xFF2E7D32)
        state is SessionState.Stopped && state.error == null -> MaterialTheme.colorScheme.outline
        state is SessionState.Connecting -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.error
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(color))
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun LevelMeter() {
    val level by MicService.levelDb.collectAsState()
    // -60 dB is an empty bar and 0 dB a full one.
    val fraction = ((level + 60) / 60).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = "Microphone level" },
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(fraction)
                .background(if (level > -3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun StatsLine() {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            text = MicService.stats?.let {
                "Round trip ${it.roundTripMs.roundToInt()} ms, dropped ${it.framesDropped}, connections ${it.connections}"
            }.orEmpty()
            delay(1000)
        }
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
}

@Composable
private fun SettingsCard(
    store: PairingStore, laptop: PairedLaptop, running: Boolean,
    transport: Transport, onTransport: (Transport) -> Unit, onChanged: () -> Unit,
) {
    val context = LocalContext.current
    var gain by remember { mutableFloatStateOf(store.gainDb) }
    var noise by remember { mutableStateOf(store.noiseSuppression) }
    var highQuality by remember { mutableStateOf(store.highQualityBluetooth) }
    var choosingDevice by remember { mutableStateOf(false) }
    var editingAddress by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) choosingDevice = true }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Connection", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(transport == Transport.WIFI, { onTransport(Transport.WIFI) }, { Text("Wi-Fi or hotspot") }, enabled = !running)
                FilterChip(transport == Transport.BLUETOOTH, { onTransport(Transport.BLUETOOTH) }, { Text("Bluetooth") }, enabled = !running)
            }
            if (transport == Transport.BLUETOOTH) {
                TextButton(enabled = !running, onClick = {
                    if (Build.VERSION.SDK_INT >= 31) askBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) else choosingDevice = true
                }) { Text(if (laptop.bluetoothAddress == null) "Choose the laptop" else "Change the laptop") }
                SwitchRow("High quality (needs a strong connection)", highQuality, !running) {
                    highQuality = it
                    store.highQualityBluetooth = it
                }
            } else {
                TextButton(enabled = !running, onClick = { editingAddress = true }) {
                    Text("Address: ${laptop.hosts.firstOrNull() ?: "unknown"}")
                }
            }

            Text("Sensitivity: ${if (gain > 0) "+" else ""}${gain.roundToInt()} dB", style = MaterialTheme.typography.titleMedium)
            Slider(gain, { gain = it; MicService.setGain(it) }, valueRange = -12f..24f, onValueChangeFinished = { store.gainDb = gain })
            SwitchRow("Reduce noise and echo", noise, !running) {
                noise = it
                store.noiseSuppression = it
            }
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
                Text("Stops with the screen off? Check battery settings")
            }
            TextButton(enabled = !running, onClick = { confirmForget = true }) {
                Text("Forget this laptop", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (choosingDevice) {
        val devices = remember { BluetoothConnector.pairedDevices(context) }
        AlertDialog(
            onDismissRequest = { choosingDevice = false },
            title = { Text("Which device is your laptop?") },
            text = {
                Column {
                    if (devices.isEmpty()) Text("No paired devices. Turn on Bluetooth and pair with the laptop in Android settings first.")
                    for ((name, address) in devices) {
                        TextButton(onClick = {
                            store.setBluetoothAddress(address)
                            choosingDevice = false
                            onChanged()
                        }) { Text(name) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text("Bluetooth settings") }
            },
        )
    }
    if (editingAddress) {
        var host by remember { mutableStateOf(laptop.hosts.firstOrNull().orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingAddress = false },
            title = { Text("Laptop address") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PocketMic normally finds the laptop by itself. If it does not, type the address shown on the laptop.")
                    OutlinedTextField(host, { host = it.trim() }, singleLine = true, label = { Text("Address") })
                }
            },
            confirmButton = {
                TextButton(enabled = host.isNotEmpty(), onClick = {
                    store.rememberAddress(host, laptop.port)
                    editingAddress = false
                    onChanged()
                }) { Text("Save") }
            },
        )
    }
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget ${laptop.name}?") },
            text = { Text("You will need to pair again to use the microphone.") },
            confirmButton = { TextButton(onClick = { confirmForget = false; store.forget(); onChanged() }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange, enabled = enabled)
    }
}

// ---------- Pairing ----------

@Composable
private fun PairingScreen(store: PairingStore, onPaired: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    var overBluetooth by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(DEFAULT_PORT.toString()) }
    var code by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf<ByteArray?>(null) }

    /** Runs the network part in the background and saves the laptop on success. */
    fun pair(hosts: List<String>, portNumber: Int, print: ByteArray, auth: AuthInfo, bluetooth: String?) {
        busy = true
        error = null
        scope.launch {
            val connector = if (overBluetooth && bluetooth != null) BluetoothConnector(context, bluetooth) else TcpConnector(hosts, portNumber)
            val result = withContext(Dispatchers.IO) { pairOnce(connector, print, store.deviceId, store.deviceName, auth) }
            busy = false
            when (result) {
                is PairResult.Failed -> error = result.message
                is PairResult.Paired -> {
                    store.save(PairedLaptop(result.receiverName, hosts, portNumber, print, result.credential, bluetooth))
                    store.transport = if (overBluetooth) Transport.BLUETOOTH else Transport.WIFI
                    onPaired()
                }
            }
        }
    }

    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@rememberLauncherForActivityResult
        val offer = PairingOffer.parse(text)
        when {
            offer == null -> error = "This is not a PocketMic pairing code."
            overBluetooth && offer.bluetoothAddress == null -> error = "The laptop has no Bluetooth address to offer. Is Bluetooth on?"
            else -> pair(offer.hosts, offer.port, offer.fingerprint, AuthInfo("token", offer.token), offer.bluetoothAddress)
        }
    }
    fun startScan() = scan.launch(
        ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
            .setOrientationLocked(false).setPrompt("Point at the code on your laptop"),
    )
    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startScan() else error = "Bluetooth pairing needs the Nearby devices permission."
    }

    Text("Use this phone as the microphone for your laptop.", style = MaterialTheme.typography.bodyLarge)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Pair with your laptop", style = MaterialTheme.typography.titleLarge)
            Text("Open PocketMic on the laptop and choose Pair phone.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!overBluetooth, { overBluetooth = false }, { Text("Wi-Fi or hotspot") }, enabled = !busy)
                FilterChip(overBluetooth, { overBluetooth = true; manual = false }, { Text("Bluetooth") }, enabled = !busy)
            }
            if (overBluetooth) Text("First pair the two devices in Android's Bluetooth settings.", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = {
                    if (overBluetooth && Build.VERSION.SDK_INT >= 31) askBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) else startScan()
                },
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Scan the QR code") }
            if (!overBluetooth && !manual) {
                TextButton(onClick = { manual = true }, enabled = !busy) { Text("Type the address instead") }
            }
        }
    }

    if (manual) Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val print = fingerprint
            if (print == null) {
                OutlinedTextField(host, { host = it.trim() }, label = { Text("Laptop address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Button(
                    enabled = !busy && host.isNotEmpty() && port.toIntOrNull() in 1..65535,
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                fingerprint = withContext(Dispatchers.IO) {
                                    PinnedTls.readFingerprint(TcpConnector(listOf(host), port.toInt()).connect())
                                }
                            } catch (_: IOException) {
                                error = "The laptop did not answer. Check the address, and that both are on the same network."
                            }
                            busy = false
                        }
                    },
                ) { Text("Continue") }
            } else {
                Text("Is this exactly the fingerprint on the laptop?", fontWeight = FontWeight.SemiBold)
                Text(Fingerprint.format(print), fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
                Text("If any character differs, stop. Someone may be pretending to be your laptop.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("6-digit code from the laptop") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy && code.length == 6, onClick = {
                        pair(listOf(host), port.toInt(), print, AuthInfo("code", code), null)
                        code = ""
                    }) { Text("It matches. Pair") }
                    OutlinedButton(enabled = !busy, onClick = { fingerprint = null; code = "" }) { Text("Cancel") }
                }
            }
        }
    }
    if (busy) CircularProgressIndicator()
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
