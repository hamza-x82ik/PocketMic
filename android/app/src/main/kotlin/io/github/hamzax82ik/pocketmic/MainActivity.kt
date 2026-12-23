package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.animation.ValueAnimator
import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import io.github.hamzax82ik.pocketmic.ui.Navigator
import io.github.hamzax82ik.pocketmic.ui.PhoneScreens
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.lightStatusIcons

/** Survives turning the phone, so the open page and a waiting permission question do too. */
internal class ScreenModel(application: Application) : AndroidViewModel(application) {
    var backend: RealBackend? = null
        private set
    lateinit var nav: Navigator
        private set

    fun connect(pairing: PairingModel): RealBackend = backend ?: RealBackend(getApplication(), pairing).also {
        backend = it
        nav = Navigator(it)
    }

    override fun onCleared() { backend?.close() }
}

/**
 * The main window of the app. All screens are in the "ui" folder. This class adds what only
 * Android can do: permission questions, the Back button and the colour of the status bar.
 */
class MainActivity : ComponentActivity() {
    internal val pairing: PairingModel by viewModels()
    private val screens: ScreenModel by viewModels()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // False can mean "never asked" or "do not ask again". The backend knows which.
        screens.backend?.answered(mayAskAgain = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
    }

    /** Android's "Remove animations" setting. */
    private var still by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = screens.connect(pairing)
        val nav = screens.nav
        app.ask = { permissions.launch(it) }
        setContent {
            val dark = isSystemInDarkTheme()
            val lightIcons = lightStatusIcons(app, nav, dark)
            SideEffect { WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !lightIcons }
            BackHandler(nav.canGoBack) { nav.back() }
            PocketMicTheme(dark, reducedMotion = still) { PhoneScreens(app, nav, WindowInsets.safeDrawing) }
        }
    }

    /** True after Home or a change to another app, but not when the phone is locked. */
    private var userLeft = false

    override fun onResume() {
        super.onResume()
        userLeft = false
        still = !ValueAnimator.areAnimatorsEnabled()
        screens.backend?.returned()
    }

    /** Android calls this just before onPause, and only if the user leaves on purpose. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        userLeft = true
    }

    override fun onPause() {
        screens.backend?.left()
        super.onPause()
        // On a slow phone the screen can already be off here, although the user pressed Home first.
        if (!userLeft) LockActivity.showIfLocking(this)
    }
}
