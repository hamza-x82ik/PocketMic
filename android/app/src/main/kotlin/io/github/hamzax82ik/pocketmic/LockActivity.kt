package io.github.hamzax82ik.pocketmic

import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.LockPage
import io.github.hamzax82ik.pocketmic.ui.PocketMicTheme
import io.github.hamzax82ik.pocketmic.ui.sessionCard
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Duovaaz's page on the lock screen: status, Mute or Unmute, Stop and Unlock.
 * Unmute and Unlock ask for the PIN or the finger. Mute and Stop work at once.
 *
 * This is a window of its own, and the only one of Duovaaz that Android shows while the phone is
 * locked. The main window stays behind the lock. This one knows nothing about pairing or settings,
 * so there is no way from here to anything else. If Android does not show it, the notification
 * still has the same buttons.
 */
class LockActivity : ComponentActivity() {
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private var now by mutableStateOf(Date())
    private var hideLaptop by mutableStateOf(true)

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            now = Date()
            closeIfUnlocked()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Newer versions of Android read this from the manifest. The screen is never kept on.
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 27) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        val dark = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)

        ContextCompat.registerReceiver(
            this, changes,
            IntentFilter(Intent.ACTION_USER_PRESENT).apply {            // unlocked, for example with a finger
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Also works while the screen is off.
        lifecycleScope.launch {
            MicService.state.first { it is SessionState.Stopped }
            finish()
        }

        val laptop = PairingStore(this).load()?.name.orEmpty()
        setContent {
            val state by MicService.state.collectAsState()
            val muted by MicService.muted.collectAsState()
            val silenced by MicService.silenced.collectAsState()
            PocketMicTheme(dark = true, reducedMotion = !ValueAnimator.areAnimatorsEnabled()) {
                LockPage(
                    sessionCard(state, muted, silenced, laptop, hideLaptop), clock(), date(),
                    painterResource(if (muted) R.drawable.ic_stat_pocketmic_muted else R.drawable.ic_stat_pocketmic),
                    WindowInsets.safeDrawing,
                    onMute = { MicService.setMuted(this, true) },
                    onUnmute = ::unmute,
                    onStop = { MicService.stop(this) },
                    onUnlock = { unlock() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        now = Date()
        hideLaptop = !mayShowDetails()
        closeIfUnlocked()
    }

    override fun onDestroy() {
        unregisterReceiver(changes)
        super.onDestroy()
    }

    /** Right after the screen goes off, the phone may not be locked yet. That is no reason to close. */
    private fun closeIfUnlocked() {
        if (power.isInteractive && !keyguard.isKeyguardLocked) finish()
    }

    /** Android asks for the PIN, the fingerprint or whatever the user has chosen. Only Android decides. */
    private fun unlock(then: () -> Unit = {}) = keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
        override fun onDismissSucceeded() {
            then()
            finish()
        }
    })

    /** Only the owner may switch the microphone on. A phone without a PIN has nothing to ask for. */
    private fun unmute() {
        val session = MicService.session ?: return         // now, and not after the PIN
        if (keyguard.isDeviceLocked) unlock { applicationContext.startActivity(UnmuteActivity.intent(this, session)) }
        else MicService.setMuted(this, false, session)
    }

    /** What the user has chosen for the contents of notifications on the lock screen also counts here. */
    private fun mayShowDetails(): Boolean {
        if (!keyguard.isDeviceSecure) return true
        val forPocketMic = getSystemService(NotificationManager::class.java).getNotificationChannel(MicService.CHANNEL)?.lockscreenVisibility
        if (forPocketMic == Notification.VISIBILITY_PRIVATE || forPocketMic == Notification.VISIBILITY_SECRET) return false
        return try {
            // Android has no public name for these two settings. If one cannot be read, nothing is shown.
            listOf("lock_screen_show_notifications", "lock_screen_allow_private_notifications")
                .all { Settings.Secure.getInt(contentResolver, it, 0) == 1 }
        } catch (_: SecurityException) {
            false
        }
    }

    /** Like the clock of the phone: 24 or 12 hours, without AM and PM. */
    private fun clock() = DateFormat.format(if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm", now).toString()
    private fun date() = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), now).toString()

    companion object {
        /**
         * Called when the main window goes to the background. The page is only for one case: the phone
         * was just locked while Duovaaz was open and a session is running.
         */
        fun showIfLocking(from: Activity) {
            if (MicService.state.value is SessionState.Stopped) return
            if (from.getSystemService(PowerManager::class.java).isInteractive) return    // the user went to another app
            from.startActivity(Intent(from, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }
}
