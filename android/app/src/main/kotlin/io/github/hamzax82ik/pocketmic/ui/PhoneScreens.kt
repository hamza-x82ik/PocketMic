package io.github.hamzax82ik.pocketmic.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.delay

/*
 * Which screen is visible, and what every button does.
 *
 * The screens never talk to the microphone service. They ask a PhoneBackend. The app answers with
 * the real service (RealBackend.kt). The program that shows the screens on a computer answers with
 * sample data. That program is not part of the app.
 */

/** Everything the screens need to know and can ask for. */
interface PhoneBackend {
    // The microphone
    /** Name of the paired laptop, or null if there is none. */
    val laptop: String?
    val facts: HomeFacts
    val inSession: Boolean

    /** The measured level of the microphone. */
    fun level(): Float
    fun start(nearbyDenied: () -> Unit)

    /** Two commands, not one that switches: pressing Mute twice in a hurry must stay muted. */
    fun mute()
    fun unmute()
    fun stop()

    // Settings
    var gainDb: Int
    var reduceNoise: Boolean
    var bluetooth: Boolean
    var highQuality: Boolean
    val address: String
    val addressPort: Int
    val chosenLaptop: String?
    fun readings(): LinkReadings?
    fun saveAddress(address: String)
    fun forget()

    // Screens of Android
    fun openAppSettings()
    fun openNotificationSettings()
    fun openBluetoothSettings()

    // Bluetooth. Both ask Android for its permission first, if it is needed.
    fun withNearbyDevices(denied: () -> Unit, granted: () -> Unit)
    val bluetoothOn: Boolean
    val pairedDevices: List<BluetoothChoice>
    fun chooseLaptop(address: String)

    // Pairing
    val cameraAllowed: Boolean
    fun askForCamera(answer: (allowed: Boolean) -> Unit)
    var pairOverBluetooth: Boolean
    val busy: Boolean

    /** Counts successful pairings. */
    val pairings: Int
    val scanProblem: ScanProblem?
    fun scanAgain()

    /** The live picture of the camera. It reports codes to the backend. */
    @Composable fun Camera()

    /** True while the user pairs by typing. */
    var typing: Boolean
    var host: String
    var port: String
    var code: String
    val canLookUp: Boolean
    val fingerprint: List<String>?
    val pairingError: String?
    fun lookUp()
    fun pairWithCode()
    fun cancelTyping()

    @Composable fun Logo()
}

enum class Page { Main, PairAgain, Scan, CameraOff, Mismatch, NearbyOff, ChooseLaptop }

enum class Sheet { Sensitivity, Connection, Address, Warning, Battery, WhyCamera, Forget }

/** Remembers where the user is. The app keeps it when the phone is turned. */
@Stable
class Navigator(private val app: PhoneBackend) {
    var page by mutableStateOf(Page.Main)
    var sheet by mutableStateOf<Sheet?>(null)
    var notice by mutableStateOf<String?>(null)

    /** The user has confirmed the fingerprint. Never true without one. */
    var compared by mutableStateOf(false)
    internal var seenPairings = app.pairings

    val canGoBack get() = sheet != null || app.typing || page != Page.Main

    fun back() {
        when {
            sheet == Sheet.Address || sheet == Sheet.Battery -> sheet = Sheet.Connection
            sheet != null -> sheet = null
            app.typing && app.fingerprint != null && compared -> compared = false
            app.typing && app.fingerprint != null -> app.cancelTyping().also { app.typing = true }
            app.typing -> app.typing = false
            else -> page = Page.Main
        }
    }

    internal fun scan() {
        if (app.cameraAllowed) openScanner() else sheet = Sheet.WhyCamera
    }

    internal fun askForCamera() {
        sheet = null
        app.askForCamera { allowed -> if (allowed) openScanner() else page = Page.CameraOff }
    }

    private fun openScanner() {
        app.scanAgain()
        page = Page.Scan
    }

    internal fun type() {
        compared = false
        page = if (app.laptop == null) Page.Main else Page.PairAgain
        app.typing = true
    }
}

@Composable
fun PhoneScreens(app: PhoneBackend, nav: Navigator, insets: WindowInsets) {
    LaunchedEffect(app.pairings) {
        if (app.pairings == nav.seenPairings) return@LaunchedEffect
        nav.seenPairings = app.pairings
        nav.page = Page.Main
        nav.sheet = null
        nav.compared = false
        nav.notice = "Paired with ${app.laptop}"
    }
    LaunchedEffect(nav.notice) {
        if (nav.notice == null) return@LaunchedEffect
        delay(NOTICE_MS)
        nav.notice = null
    }
    WithOverlay(overlay(app, nav), nav.notice, insets) {
        if (app.typing) TypingPages(app, nav, insets) else when (nav.page) {
            Page.Main -> if (app.laptop == null) First(app, nav, insets) else Home(app, nav, insets)
            Page.PairAgain -> First(app, nav, insets)
            Page.Scan -> ScanScreen(app.busy, app.scanProblem, !app.pairOverBluetooth, app::scanAgain, nav::type, nav::back, insets) { app.Camera() }
            Page.CameraOff -> CameraOffScreen(!app.pairOverBluetooth, nav::type, app::openAppSettings, nav::back, insets)
            Page.Mismatch -> MismatchScreen(nav::type, nav::back, insets)
            Page.NearbyOff -> NearbyOffScreen(app::openAppSettings, nav::back, insets)
            Page.ChooseLaptop -> ChooseLaptopScreen(app.bluetoothOn, app.pairedDevices, {
                app.chooseLaptop(it)
                nav.page = Page.Main
            }, app::openBluetoothSettings, nav::back, insets)
        }
    }
}

/** The clock and the symbols at the top of the phone lie on the status colour. Must they be light? */
fun lightStatusIcons(app: PhoneBackend, nav: Navigator, dark: Boolean): Boolean {
    val home = nav.page == Page.Main && !app.typing && app.laptop != null
    return if (home) (if (dark) DarkMicColors else LightMicColors).field(app.facts.tone).content.luminance() > 0.5f else dark
}

private const val NOTICE_MS = 4200L

@Composable
private fun Home(app: PhoneBackend, nav: Navigator, insets: WindowInsets) {
    val actions = HomeActions(
        start = { app.start { nav.page = Page.NearbyOff } }, mute = app::mute, unmute = app::unmute, stop = app::stop,
        openSensitivity = { nav.sheet = Sheet.Sensitivity }, openConnection = { nav.sheet = Sheet.Connection },
        openWarning = { nav.sheet = Sheet.Warning }, pairAgain = { nav.page = Page.PairAgain },
    )
    HomeScreen(app.facts, app::level, actions, insets)
}

@Composable
private fun First(app: PhoneBackend, nav: Navigator, insets: WindowInsets) = FirstScreen(
    app.pairOverBluetooth, { app.pairOverBluetooth = it },
    onScan = { if (app.pairOverBluetooth) app.withNearbyDevices({ nav.page = Page.NearbyOff }) { nav.scan() } else nav.scan() },
    onType = nav::type, enabled = !app.busy, insets = insets,
) { app.Logo() }

@Composable
private fun TypingPages(app: PhoneBackend, nav: Navigator, insets: WindowInsets) {
    val fingerprint = app.fingerprint
    when {
        fingerprint == null -> AddressScreen(
            app.host, { app.host = it }, app.port, { app.port = it }, app.busy, app.pairingError, app.canLookUp,
            onContinue = { nav.compared = false; app.lookUp() }, onBack = nav::back, insets = insets,
        )
        !nav.compared -> FingerprintScreen(fingerprint, onSame = { nav.compared = true }, onDifferent = {
            app.cancelTyping()
            nav.page = Page.Mismatch
        }, onBack = nav::back, insets = insets)
        else -> CodeScreen(app.code, { app.code = it }, app.busy, app.pairingError, app::pairWithCode, nav::back, insets)
    }
}

private fun overlay(app: PhoneBackend, nav: Navigator): Overlay? {
    val close = { nav.sheet = null }
    val laptop = app.laptop.orEmpty()
    return when (nav.sheet) {
        null -> null
        Sheet.Sensitivity -> Overlay.Panel("Sensitivity", close) {
            SensitivityPanel(app.gainDb, { app.gainDb = it }, app.inSession, app.facts.metering, app::level, app.reduceNoise) { app.reduceNoise = it }
        }
        Sheet.Connection -> Overlay.Panel("Connection", close) {
            // The numbers change all the time, so they are read once per second.
            val readings by produceState(app.readings(), app.inSession) {
                while (true) {
                    value = app.readings()
                    delay(1000)
                }
            }
            ConnectionPanel(app.bluetooth, app.inSession, "${app.address}, port ${app.addressPort}", app.chosenLaptop, app.highQuality, readings, ConnectionActions(
                chooseBluetooth = { app.bluetooth = it }, openAddress = { nav.sheet = Sheet.Address },
                chooseLaptop = { chooseLaptop(app, nav) }, highQuality = { app.highQuality = it },
                openBatteryHelp = { nav.sheet = Sheet.Battery }, forget = { nav.sheet = Sheet.Forget },
            ))
        }
        Sheet.Address -> Overlay.Panel("Laptop address", close) {
            AddressPanel(app.address) {
                app.saveAddress(it)
                close()
                nav.notice = "Address saved. Tap Start to try it."
            }
        }
        Sheet.Battery -> Overlay.Panel("Screen-off use", close) { BatteryPanel(app::openAppSettings) }
        Sheet.Warning -> app.facts.warning.let { warning ->
            // The reason can go away while the panel is open, for example after a visit to the settings.
            if (warning == null) Overlay.Panel("All sorted", close) { Nothing() }
            else Overlay.Panel(warning.title, close) { WarningPanel(warning) { act(warning.kind, app, nav) } }
        }
        Sheet.WhyCamera -> Overlay.Question(
            "Camera, just for the code",
            "Android will ask for camera access. PocketMic uses it to read the pairing code and nothing else.",
            "Not now", "Continue", close, onYes = nav::askForCamera,
        )
        Sheet.Forget -> Overlay.Question(
            "Forget $laptop?", "You\u2019ll need to pair again before this phone can be its microphone.",
            "Keep", "Forget", close, destructive = true,
        ) {
            app.forget()
            close()
            nav.notice = "Forgot $laptop"
        }
    }
}

private fun act(kind: WarningKind, app: PhoneBackend, nav: Navigator) = when (kind) {
    WarningKind.WhatToCheck -> nav.sheet = Sheet.Connection
    WarningKind.MicrophoneOff -> app.openAppSettings()
    WarningKind.NoLaptop -> chooseLaptop(app, nav)
    WarningKind.NoLockScreenControls -> app.openNotificationSettings()
}

private fun chooseLaptop(app: PhoneBackend, nav: Navigator) {
    nav.sheet = null
    app.withNearbyDevices(denied = { nav.page = Page.NearbyOff }, granted = { nav.page = Page.ChooseLaptop })
}
