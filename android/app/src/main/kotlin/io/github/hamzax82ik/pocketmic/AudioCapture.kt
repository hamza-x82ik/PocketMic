package io.github.hamzax82ik.pocketmic

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import io.github.hamzax82ik.pocketmic.core.FrameAssembler
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Reads the microphone on its own thread and delivers complete 10 ms frames.
 * It knows nothing about networks. Create it with [open].
 */
class AudioCapture private constructor(
    private var record: AudioRecord,
    val sampleRate: Int,
    private val noiseSuppression: Boolean,
) {
    @Volatile private var running = true
    private var worker: Thread? = null
    private val callbackExecutor = Executors.newSingleThreadExecutor()

    fun start(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit, onFailed: () -> Unit) {
        worker = thread(name = "pocketmic-capture") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                var attempts = 0
                while (running) {
                    val started = System.nanoTime()
                    readUntilError(onFrame, onSilenced)
                    record.release()
                    if (!running) return@thread
                    // The audio system restarted, for example. Try a few times before giving up.
                    if (System.nanoTime() - started > 10_000_000_000) attempts = 0
                    if (++attempts > 5) break
                    Thread.sleep(500)
                    record = create(sampleRate, noiseSuppression) ?: break
                }
                if (running) onFailed()
            } finally {
                record.release()
                callbackExecutor.shutdown()
            }
        }
    }

    private fun readUntilError(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit) {
        // Android gives an app silence while a phone call uses the microphone. Tell the user.
        val callback = if (Build.VERSION.SDK_INT >= 29) {
            object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    onSilenced(configs.any { it.isClientSilenced })
                }
            }.also { record.registerAudioRecordingCallback(callbackExecutor, it) }
        } else {
            null
        }
        try {
            record.startRecording()
            val assembler = FrameAssembler(sampleRate / 100, onFrame)
            val buffer = ShortArray(sampleRate / 100)
            while (running) {
                val count = record.read(buffer, 0, buffer.size)
                if (count < 0) return
                assembler.add(buffer, count)
            }
            record.stop()
        } catch (_: IllegalStateException) {
            // The recorder could not start or was taken away. The caller decides what to do.
        } finally {
            if (Build.VERSION.SDK_INT >= 29 && callback != null) record.unregisterAudioRecordingCallback(callback)
        }
    }

    /** Releases the microphone. Waits briefly so that it is really free afterwards. */
    fun stop() {
        running = false
        val thread = worker
        if (thread != null) {
            thread.join(1000)
        } else {
            // Opened but never started: nobody else would release the microphone.
            record.release()
            callbackExecutor.shutdown()
        }
    }

    companion object {
        /** Tries the wanted rates in order. Returns null if the microphone cannot be used. */
        fun open(rates: List<Int>, noiseSuppression: Boolean): AudioCapture? {
            for (rate in rates) create(rate, noiseSuppression)?.let { return AudioCapture(it, rate, noiseSuppression) }
            return null
        }

        @SuppressLint("MissingPermission") // MicService checks the permission before calling this.
        private fun create(rate: Int, noiseSuppression: Boolean): AudioRecord? {
            val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) return null
            // The phone's own echo and noise filters are part of the "voice communication" source.
            val source = if (noiseSuppression) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC
            val record = try {
                AudioRecord(
                    source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimum, rate / 100 * 2 * 4),
                )
            } catch (_: IllegalArgumentException) {
                return null
            } catch (_: SecurityException) {
                return null
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
            return null
        }
    }
}
