package io.github.hamzax82ik.pocketmic

import android.Manifest
import android.app.KeyguardManager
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
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.hamzax82ik.pocketmic.core.AuthInfo
import io.github.hamzax82ik.pocketmic.core.Connector
import io.github.hamzax82ik.pocketmic.core.Loudness
import io.github.hamzax82ik.pocketmic.core.MicSession
import io.github.hamzax82ik.pocketmic.core.SessionConfig
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.core.SessionStats
import io.github.hamzax82ik.pocketmic.core.WifiConnector
import io.github.hamzax82ik.pocketmic.ui.SessionCard
import io.github.hamzax82ik.pocketmic.ui.sessionCard
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps the microphone and the connection running while the screen is off. It
 * only starts when the user presses Start, never at boot. It shows a notification
 * with Mute and Stop, unless the user has turned notifications off.
 *
 * All fields are used on the main thread only. Slow work, such as opening the
 * microphone, runs on other threads and hands its result back to the main thread.
 */
class MicService : Service() {
    private val main = Handler(Looper.getMainLooper())

    /**
     * Everything that belongs to one press of Start. A result that arrives late
     * carries its own Run and is thrown away if that is no longer the current one.
     */
    private class Run(val id: String) {
        var capture: Microphone? = null
        var session: MicSession? = null

        @Volatile var over = false
            private set

        @Synchronized fun end() { over = true }

        /** Asked right before a microphone is opened. From then on it counts as in use, until [holds] says otherwise. */
        @Synchronized fun mayOpen(): Boolean {
            if (!over) holds(this, true)
            return !over
        }

        /** For reports from the recording thread. After [end] none of them reaches the screen anymore. */
        @Synchronized fun report(change: () -> Unit) { if (!over) change() }
    }

    private var current: Run? = null

    /** Only for the text of the notification. */
    private var laptopName = ""
    private var lastStartId = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val id = intent?.data?.schemeSpecificPart
        if (intent?.action == ACTION_START) {
            if (current == null) begin(Run(id.orEmpty()))
        } else if (id != null && id == current?.id) when (intent.action) {
            ACTION_MUTE -> setMuted(true)
            // Whoever holds the locked phone may mute and stop, but must not switch the microphone on.
            ACTION_UNMUTE -> if (!getSystemService(KeyguardManager::class.java).isDeviceLocked) setMuted(false)
            ACTION_STOP -> finish(SessionState.Stopped(null))
        }
        // Everything else was meant for an earlier session. It must not touch this one.
        if (current == null) stopSelf(startId)
        // Android must not restart the microphone by itself.
        return START_NOT_STICKY
    }

    /** Counts from the first moment on. While the microphone is still opening, [proceed] picks it up. */
    private fun setMuted(muted: Boolean) {
        val run = current ?: return
        mutableMuted.value = muted
        run.session?.setMuted(muted)
        updateNotification()
    }

    private fun begin(run: Run) {
        // Must happen within seconds of startForegroundService, so it comes first.
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification(run), type)
            else startForeground(NOTIFICATION_ID, notification(run))
        } catch (_: SecurityException) {
            return finish(SessionState.Stopped("Allow the microphone permission first."))
        } catch (_: IllegalStateException) {
            return finish(SessionState.Stopped("Android did not allow the microphone to start. Open the app and try again."))
        }

        // Android ended the whole app after Start was pressed. Never switch the microphone on much later.
        if (run.id != session) return finish(SessionState.Stopped("Android closed Duovaaz while it started. Press Start again."))

        current = run
        val store = PairingStore(this)
        acquireLocks(store.transport == Transport.BLUETOOTH)
        // Reading the stored key and opening the microphone can take a while.
        thread(name = "pocketmic-open", isDaemon = true) {
            val prepared = prepare(run, store)
            main.post { proceed(run, store, prepared) }
        }
    }

    private sealed interface Prepared {
        class Ready(val laptop: PairedLaptop, val connector: Connector, val microphone: Microphone) : Prepared
        class Problem(val message: String) : Prepared
    }

    /** Runs in the background and changes nothing in the service. */
    private fun prepare(run: Run, store: PairingStore): Prepared {
        val laptop = store.load() ?: return Prepared.Problem("Pair with a laptop first.")
        if (!mayRecord()) return Prepared.Problem("Allow the microphone permission first.")
        val bluetooth = store.transport == Transport.BLUETOOTH
        val connector = if (bluetooth) {
            BluetoothConnector(this, laptop.bluetoothAddress ?: return Prepared.Problem("Choose the laptop from the Bluetooth list first."))
        } else {
            WifiConnector(laptop.hosts, laptop.port, laptop.fingerprint, store::rememberAddress)
        }
        val rates = if (bluetooth && !store.highQualityBluetooth) listOf(16000) else listOf(48000, 44100)
        // One after the other: an earlier Start may still be opening the microphone.
        if (!opening.tryLock(5, TimeUnit.SECONDS)) return Prepared.Problem(NOT_RELEASED)
        try {
            if (previousCapture?.awaitReleased(2000) == false) return Prepared.Problem(NOT_RELEASED)
            if (!run.mayOpen()) return Prepared.Problem("Stopped")    // nobody needs this microphone anymore
            val microphone = openMicrophone(rates, store.noiseSuppression)
            if (microphone == null) {
                holds(run, false)
                return Prepared.Problem("The microphone is not available. Is another app using it?")
            }
            previousCapture = microphone
            return Prepared.Ready(laptop, connector, microphone)
        } finally {
            opening.unlock()
        }
    }

    private fun mayRecord() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun proceed(run: Run, store: PairingStore, prepared: Prepared) {
        // Stop was pressed while the microphone was still opening.
        if (current !== run) {
            if (prepared is Prepared.Ready) release(run, prepared.microphone)
            return
        }
        if (prepared !is Prepared.Ready) return finish(SessionState.Stopped((prepared as Prepared.Problem).message))
        val (laptop, microphone) = prepared.laptop to prepared.microphone
        val session = MicSession(
            SessionConfig(
                laptop.fingerprint, store.deviceId, store.deviceName,
                AuthInfo("credential", laptop.credential), microphone.sampleRate,
                startMuted = mutableMuted.value,
            ),
            prepared.connector,
            onState = { state -> main.post { onSessionState(run, state) } },
        )
        run.capture = microphone
        run.session = session
        laptopName = laptop.name
        updateNotification()
        mutableGain.value = store.gainDb
        microphone.start(
            onFrame = { frame ->
                Loudness.applyGain(frame, mutableGain.value)
                val level = if (session.muted) -100f else Loudness.peakDb(frame)
                run.report { mutableLevel.value = level }
                session.offer(frame)
            },
            onSilenced = { silenced ->
                run.report { mutableSilenced.value = silenced }
                main.post { if (current === run) updateNotification() }
            },
            onFailed = {
                main.post {
                    if (current === run) finish(SessionState.Stopped(
                        if (mayRecord()) "The microphone stopped working. Press Start to try again."
                        else "The microphone permission was taken away. Allow it again and press Start.",
                    ))
                }
            },
        )
        active = session
        session.start()
    }

    private fun onSessionState(from: Run, state: SessionState) {
        // A late message from the previous session must not end the new one.
        if (current !== from) return
        if (state is SessionState.Stopped) return finish(state)
        mutableState.value = state
        updateNotification()
    }

    /** The only way out: releases the microphone, the connection and the notification. Never waits. */
    private fun finish(end: SessionState.Stopped) {
        val run = current
        run?.end()
        current = null
        session = null                                     // from here on, every old button is without effect
        active = null
        lastEnded = run
        run?.capture?.let { release(run, it) }
        run?.session?.stop()
        releaseLocks()
        mutableLevel.value = -100f
        mutableSilenced.value = false
        mutableMuted.value = false                         // every Start begins unmuted
        mutableState.value = end
        stopForeground(STOP_FOREGROUND_REMOVE)
        // With the id, Android keeps the service if the user has already pressed Start again.
        stopSelf(lastStartId)
    }

    /**
     * No sound is sent anymore, but the microphone is only off when Android has given it back. Until
     * then [released] is false. If it takes long, the user is told, and told again when it is over.
     */
    private fun release(run: Run, microphone: Microphone) {
        microphone.stop()
        fun error() = (mutableState.value as? SessionState.Stopped)?.error
        thread(name = "pocketmic-release", isDaemon = true) {
            if (!microphone.awaitReleased(3000)) {
                main.post {
                    // A newer session may be running, or may have ended with a message of its own.
                    val nothingNewer = lastEnded === run || error() == null
                    if (mutableState.value is SessionState.Stopped && nothingNewer) mutableState.value = SessionState.Stopped(NOT_RELEASED)
                }
                while (!microphone.awaitReleased(60_000)) Unit
            }
            holds(run, false)
            main.post { if (released.value && error() == NOT_RELEASED) mutableState.value = SessionState.Stopped(null) }
        }
    }

    override fun onDestroy() {
        if (current != null) finish(SessionState.Stopped("Android stopped the microphone."))
        super.onDestroy()
    }

    @Suppress("DEPRECATION") // The high-performance mode is the one that works while the screen is off.
    private fun acquireLocks(bluetooth: Boolean) {
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Duovaaz:session").apply {
                // Released in finish(). The limit is only a safety net for a forgotten session.
                acquire(12 * 60 * 60 * 1000L)
            }
        if (bluetooth) return
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Duovaaz:wifi").apply { acquire() }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { active?.retryNow() }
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
        val run = current ?: return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(run))
    }

    /**
     * While it is closed, Android draws the notification itself, from the title and the text. Opened,
     * it shows our own card with the two buttons. The same two buttons are also added as actions:
     * a watch, for example, cannot draw the card and shows the actions instead.
     */
    private fun notification(run: Run): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Microphone in use", NotificationManager.IMPORTANCE_LOW),
        )
        fun command(name: String) = PendingIntent.getService(
            this, name.hashCode(), command(this, name, run.id), PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(icon: Int, label: String, intent: PendingIntent, unlockFirst: Boolean = false) =
            Notification.Action.Builder(Icon.createWithResource(this, icon), label, intent)
                .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(unlockFirst) }.build()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val muted = mutableMuted.value
        val icon = if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic
        val muteLabel = if (muted) "Unmute" else "Mute"
        val stop = command(ACTION_STOP)
        // On a locked phone, Android asks for the PIN before it opens a window, but not before a command.
        val muteButton = if (!muted) command(ACTION_MUTE)
            else PendingIntent.getActivity(this, 1, UnmuteActivity.intent(this, run.id), PendingIntent.FLAG_IMMUTABLE)

        fun builder(card: SessionCard) = Notification.Builder(this, CHANNEL)
            .setSmallIcon(icon)
            .setContentTitle(card.title)
            .setContentText(card.text)
            .setColor(getColor(R.color.card))
            .setColorized(true)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(action(icon, muteLabel, command(if (muted) ACTION_UNMUTE else ACTION_MUTE), unlockFirst = muted))
            .addAction(action(R.drawable.ic_stop, getString(R.string.stop), stop))
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }

        fun card(hideLaptop: Boolean) = sessionCard(mutableState.value, muted, mutableSilenced.value, laptopName, hideLaptop)

        // Android picks one of the two. If the user hides details on the lock screen, it shows the
        // second one there. That one has the buttons but does not name the laptop.
        val withoutDetails = card(hideLaptop = true).let {
            builder(it).setCustomContentView(privateCard(it, muteLabel, muteButton, stop)).setVisibility(Notification.VISIBILITY_PUBLIC).build()
        }
        // Android colours only cards of a running service, and marks only the main one by itself.
        withoutDetails.flags = withoutDetails.flags or Notification.FLAG_FOREGROUND_SERVICE
        return card(hideLaptop = false).let {
            builder(it).setCustomBigContentView(openedCard(it, icon, muteLabel, muteButton, stop))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(withoutDetails).build()
        }
    }

    private fun cardViews(layout: Int, card: SessionCard, muteLabel: String, mute: PendingIntent, stop: PendingIntent) =
        RemoteViews(packageName, layout).apply {
            setTextViewText(R.id.card_title, card.title)
            setTextViewText(R.id.card_mute, muteLabel)
            setOnClickPendingIntent(R.id.card_mute, mute)
            setOnClickPendingIntent(R.id.card_stop, stop)
            // Android 12 and newer add the edges, the icon and the name of the app.
            if (Build.VERSION.SDK_INT >= 31) setViewPadding(R.id.card, 0, 0, 0, 0)
        }

    /** One line without details. Its text only grows a little, or the buttons would not fit. */
    private fun privateCard(card: SessionCard, muteLabel: String, mute: PendingIntent, stop: PendingIntent) =
        cardViews(R.layout.notification_card_private, card, muteLabel, mute, stop).apply {
            val scale = resources.configuration.fontScale
            if (scale > 1.1f) for ((view, size) in listOf(R.id.card_title to 14, R.id.card_mute to 15, R.id.card_stop to 15)) {
                setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_SP, size * 1.1f / scale)
            }
        }

    private fun openedCard(card: SessionCard, icon: Int, muteLabel: String, mute: PendingIntent, stop: PendingIntent) =
        cardViews(R.layout.notification_card, card, muteLabel, mute, stop).apply {
            setTextViewText(R.id.card_text, card.text)
            setViewVisibility(R.id.card_text, if (card.text.isEmpty()) View.GONE else View.VISIBLE)
            if (Build.VERSION.SDK_INT >= 31) {
                setViewVisibility(R.id.card_header, View.GONE)
            } else {
                setImageViewResource(R.id.card_icon, icon)
                setInt(R.id.card_icon, "setColorFilter", getColor(R.color.card_secondary))
            }
            // Both buttons must fit next to each other, also with very large text.
            val scale = resources.configuration.fontScale
            if (scale > 1f) for (button in listOf(R.id.card_mute, R.id.card_stop)) {
                setTextViewTextSize(button, TypedValue.COMPLEX_UNIT_SP, 17 * minOf(1f, 1.3f / scale))
                val edge = (14 * resources.displayMetrics.density).toInt()
                setViewPadding(button, edge, 0, edge, 0)
            }
        }

    companion object {
        private const val ACTION_START = "start"
        // Two commands instead of "toggle": tapping Mute twice in a hurry must not unmute.
        private const val ACTION_MUTE = "mute"
        private const val ACTION_UNMUTE = "unmute"
        private const val ACTION_STOP = "stop"
        internal const val CHANNEL = "microphone"
        private const val NOTIFICATION_ID = 1
        private const val NOT_RELEASED =
            "Stopped, but Android has not released the microphone. Close Duovaaz in the list of recent apps and open it again."

        // The screen reads these. They live here because the service outlives the screen.
        private val mutableState = MutableStateFlow<SessionState>(SessionState.Stopped(null))
        private val mutableLevel = MutableStateFlow(-100f)
        /** What the user wants. The screen, the notification and the session all follow this one value. */
        private val mutableMuted = MutableStateFlow(false)
        private val mutableSilenced = MutableStateFlow(false)
        private val mutableGain = MutableStateFlow(0f)
        @Volatile private var active: MicSession? = null

        /** Held while a microphone is being opened. */
        private val opening = ReentrantLock()

        /** The last opened microphone. The next Start waits for its release, so that there are never two. */
        @Volatile private var previousCapture: Microphone? = null

        /** Replaced by tests, which must never record a real person. */
        @Volatile internal var openMicrophone: (rates: List<Int>, noiseSuppression: Boolean) -> Microphone? =
            { rates, noiseSuppression -> AudioCapture.open(rates, noiseSuppression) }

        /**
         * The name of the running session, null without one. Every Start makes a new random one. So a
         * button from an earlier session never fits, not even after Android has restarted the app.
         */
        @Volatile var session: String? = null
            private set

        @Volatile private var lastEnded: Run? = null

        /** The runs that are opening a microphone or have one. Also their own lock. */
        private val holders = mutableSetOf<Run>()
        private val mutableReleased = MutableStateFlow(true)

        private fun holds(run: Run, microphone: Boolean) = synchronized(holders) {
            if (microphone) holders += run else holders -= run
            mutableReleased.value = holders.isEmpty()
        }

        val state: StateFlow<SessionState> = mutableState.asStateFlow()

        /** True only if Duovaaz has no microphone open. Android has confirmed it, nothing is estimated. */
        val released: StateFlow<Boolean> = mutableReleased.asStateFlow()
        val levelDb: StateFlow<Float> = mutableLevel.asStateFlow()
        val muted: StateFlow<Boolean> = mutableMuted.asStateFlow()

        /** True while Android gives us silence, usually because of a phone call. */
        val silenced: StateFlow<Boolean> = mutableSilenced.asStateFlow()
        val stats: SessionStats? get() = active?.stats

        fun setGain(db: Float) { mutableGain.value = db }

        /** Call only while the app is visible and the microphone permission is granted. */
        fun start(context: Context) {
            if (mutableState.value !is SessionState.Stopped) return
            val id = UUID.randomUUID().toString()
            session = id
            mutableState.value = SessionState.Connecting
            try {
                context.startForegroundService(command(context, ACTION_START, id))
            } catch (_: IllegalStateException) {
                session = null
                mutableState.value = SessionState.Stopped("Android did not allow the microphone to start. Open the app and try again.")
            }
        }

        /** False if the user has turned notifications off. Then the lock screen shows no Mute and Stop. */
        fun canShowControls(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        /** Without [session], the command is for the session that is running now. */
        fun setMuted(context: Context, muted: Boolean, session: String? = this.session) =
            send(context, if (muted) ACTION_MUTE else ACTION_UNMUTE, session)

        fun stop(context: Context, session: String? = this.session) = send(context, ACTION_STOP, session)

        private fun send(context: Context, action: String, session: String?) {
            if (session != null) context.startService(command(context, action, session))
        }

        /**
         * The session is part of the address, not an extra. Android treats two buttons that differ only
         * in their extras as the same one.
         */
        private fun command(context: Context, action: String, session: String) =
            Intent(context, MicService::class.java).setAction(action).setData(sessionUri(session))

        internal fun sessionUri(session: String): Uri = Uri.fromParts("duovaaz-session", session, null)
    }
}
