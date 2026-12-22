package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import io.github.hamzax82ik.pocketmic.core.AuthInfo
import io.github.hamzax82ik.pocketmic.core.Loudness
import io.github.hamzax82ik.pocketmic.core.MicSession
import io.github.hamzax82ik.pocketmic.core.SessionConfig
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.core.SessionStats
import io.github.hamzax82ik.pocketmic.core.WifiConnector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps the microphone and the connection running while the screen is off. It
 * only starts when the user presses Start, never at boot, and always shows a
 * notification with a Stop button.
 */
class MicService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var capture: AudioCapture? = null
    private var session: MicSession? = null
    private var lastStartId = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> if (session == null) begin()
            ACTION_TOGGLE_MUTE -> session?.let {
                it.setMuted(!it.muted)
                mutableMuted.value = it.muted
                updateNotification()
            }
            ACTION_STOP -> finish(SessionState.Stopped(null))
        }
        // Android must not restart the microphone by itself.
        return START_NOT_STICKY
    }

    private fun begin() {
        // Must happen within seconds of startForegroundService, so it comes first.
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification("Connecting"), type)
            else startForeground(NOTIFICATION_ID, notification("Connecting"))
        } catch (_: SecurityException) {
            return finish(SessionState.Stopped("Allow the microphone permission first."))
        } catch (_: IllegalStateException) {
            return finish(SessionState.Stopped("Android did not allow the microphone to start. Open the app and try again."))
        }

        val store = PairingStore(this)
        val laptop = store.load() ?: return finish(SessionState.Stopped("Pair with a laptop first."))
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return finish(SessionState.Stopped("Allow the microphone permission first."))
        }

        val bluetooth = store.transport == Transport.BLUETOOTH
        val rates = if (bluetooth && !store.highQualityBluetooth) listOf(16000) else listOf(48000, 44100)
        val mic = AudioCapture.open(rates, store.noiseSuppression)
            ?: return finish(SessionState.Stopped("The microphone is not available. Is another app using it?"))
        capture = mic

        val connector = if (bluetooth) {
            val address = laptop.bluetoothAddress
                ?: return finish(SessionState.Stopped("Choose the laptop from the Bluetooth list first."))
            BluetoothConnector(this, address)
        } else {
            WifiConnector(laptop.hosts, laptop.port, laptop.fingerprint, store::rememberAddress)
        }
        lateinit var current: MicSession
        current = MicSession(
            SessionConfig(
                laptop.fingerprint, store.deviceId, store.deviceName,
                AuthInfo("credential", laptop.credential), mic.sampleRate,
            ),
            connector,
            onState = { state -> main.post { onSessionState(current, state) } },
        )
        session = current
        mutableMuted.value = false
        mutableGain.value = store.gainDb
        acquireLocks(bluetooth)
        mic.start(
            onFrame = { frame ->
                Loudness.applyGain(frame, mutableGain.value)
                mutableLevel.value = if (current.muted) -100f else Loudness.peakDb(frame)
                current.offer(frame)
            },
            onSilenced = { mutableSilenced.value = it },
            onFailed = {
                main.post {
                    if (session === current) finish(SessionState.Stopped("The microphone stopped working. Press Start to try again."))
                }
            },
        )
        active = current
        current.start()
    }

    private fun onSessionState(from: MicSession, state: SessionState) {
        // A late message from the previous session must not end the new one.
        if (session !== from) return
        if (state is SessionState.Stopped) return finish(state)
        mutableState.value = state
        updateNotification()
    }

    /** The only way out: releases the microphone, the connection and the notification. */
    private fun finish(end: SessionState.Stopped) {
        capture?.stop()
        capture = null
        session?.stop()
        session = null
        active = null
        releaseLocks()
        mutableLevel.value = -100f
        mutableSilenced.value = false
        mutableState.value = end
        stopForeground(STOP_FOREGROUND_REMOVE)
        // With the id, Android keeps the service if the user has already pressed Start again.
        stopSelf(lastStartId)
    }

    override fun onDestroy() {
        if (session != null || capture != null) finish(SessionState.Stopped("Android stopped the microphone."))
        super.onDestroy()
    }

    @Suppress("DEPRECATION") // The high-performance mode is the one that works while the screen is off.
    private fun acquireLocks(bluetooth: Boolean) {
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketMic:session").apply {
                // Released in finish(). The limit is only a safety net for a forgotten session.
                acquire(12 * 60 * 60 * 1000L)
            }
        if (bluetooth) return
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PocketMic:wifi").apply { acquire() }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { session?.retryNow() }
        }
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback)
        networkCallback = callback
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        networkCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        wakeLock = null
        wifiLock = null
        networkCallback = null
    }

    private fun updateNotification() {
        val text = when (val s = mutableState.value) {
            is SessionState.Live -> if (mutableMuted.value) "Muted" else "Microphone is live on ${s.receiverName}"
            is SessionState.Muted -> "Muted"
            is SessionState.Reconnecting -> "Reconnecting"
            else -> "Connecting"
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun notification(text: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Microphone in use", NotificationManager.IMPORTANCE_LOW),
        )
        fun action(name: String, label: String): Notification.Action {
            val intent = PendingIntent.getService(
                this, name.hashCode(), Intent(this, MicService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
            )
            return Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_mic), label, intent).build()
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val muted = session?.muted == true
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
            .setContentTitle("PocketMic")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(action(ACTION_TOGGLE_MUTE, if (muted) "Unmute" else "Mute"))
            .addAction(action(ACTION_STOP, "Stop"))
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_TOGGLE_MUTE = "toggleMute"
        private const val ACTION_STOP = "stop"
        private const val CHANNEL = "microphone"
        private const val NOTIFICATION_ID = 1

        // The screen reads these. They live here because the service outlives the screen.
        private val mutableState = MutableStateFlow<SessionState>(SessionState.Stopped(null))
        private val mutableLevel = MutableStateFlow(-100f)
        private val mutableMuted = MutableStateFlow(false)
        private val mutableSilenced = MutableStateFlow(false)
        private val mutableGain = MutableStateFlow(0f)
        @Volatile private var active: MicSession? = null

        val state: StateFlow<SessionState> = mutableState.asStateFlow()
        val levelDb: StateFlow<Float> = mutableLevel.asStateFlow()
        val muted: StateFlow<Boolean> = mutableMuted.asStateFlow()

        /** True while Android gives us silence, usually because of a phone call. */
        val silenced: StateFlow<Boolean> = mutableSilenced.asStateFlow()
        val stats: SessionStats? get() = active?.stats

        fun setGain(db: Float) { mutableGain.value = db }

        /** Call only while the app is visible and the microphone permission is granted. */
        fun start(context: Context) {
            if (active != null) return
            mutableState.value = SessionState.Connecting
            context.startForegroundService(Intent(context, MicService::class.java).setAction(ACTION_START))
        }

        fun toggleMute(context: Context) = send(context, ACTION_TOGGLE_MUTE)
        fun stop(context: Context) = send(context, ACTION_STOP)

        private fun send(context: Context, action: String) {
            context.startService(Intent(context, MicService::class.java).setAction(action))
        }
    }
}
