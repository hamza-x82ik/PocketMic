package io.github.hamzax82ik.pocketmic

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import io.github.hamzax82ik.pocketmic.core.BufferReader
import io.github.hamzax82ik.pocketmic.core.CaptureLoop
import io.github.hamzax82ik.pocketmic.core.Recorder
import io.github.hamzax82ik.pocketmic.core.SoundBuffer

/** What [MicService] needs from a microphone. Tests use a pretend one that never records anything. */
interface Microphone {
    val sampleRate: Int
    fun start(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit, onFailed: () -> Unit)

    /** Never blocks. No frame is delivered anymore. The microphone is released in the background. */
    fun stop()

    /** Waits until the microphone is really free. Not for the main thread. */
    fun awaitReleased(ms: Long): Boolean
}

/**
 * The phone's microphone. It delivers complete 10 ms frames and knows nothing about
 * networks. The threading is in [CaptureLoop]; this class only talks to Android.
 * Create it with [open], which can take a moment, so not on the main thread.
 */
class AudioCapture private constructor(
    first: AudioRecord, override val sampleRate: Int, noiseSuppression: Boolean,
) : Microphone {
    @Volatile private var onSilenced: (Boolean) -> Unit = {}
    private val loop = CaptureLoop(
        AndroidRecorder(first), sampleRate, reopen = { create(sampleRate, noiseSuppression)?.let(::AndroidRecorder) },
    )

    override fun start(onFrame: (ShortArray) -> Unit, onSilenced: (Boolean) -> Unit, onFailed: () -> Unit) {
        this.onSilenced = onSilenced
        loop.start({ Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }, onFrame, onFailed)
    }

    override fun stop() = loop.stop()
    override fun awaitReleased(ms: Long): Boolean = loop.awaitReleased(ms)

    private inner class AndroidRecorder(private val record: AudioRecord) : Recorder {
        // Android gives an app silence while a phone call uses the microphone. Tell the user.
        private val callback = if (Build.VERSION.SDK_INT >= 29) {
            object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    onSilenced(configs.any { it.isClientSilenced })
                }
            }.also { record.registerAudioRecordingCallback({ task -> task.run() }, it) }
        } else {
            null
        }

        private val stamp = AudioTimestamp()
        private val reader = BufferReader(object : SoundBuffer {
            override fun take(into: ShortArray, offset: Int, count: Int, wait: Boolean) =
                record.read(into, offset, count, if (wait) AudioRecord.READ_BLOCKING else AudioRecord.READ_NON_BLOCKING)

            override fun recordedAt(sample: Long): Long? {
                if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) != AudioRecord.SUCCESS) return null
                return stamp.nanoTime + (sample - stamp.framePosition) * 1_000_000_000 / record.sampleRate
            }
        })

        override fun start() {
            reader.started()                               // first: nothing can be older than this
            record.startRecording()
        }
        override fun read(buffer: ShortArray) = reader.read(buffer)
        override fun recordedSince() = reader.recordedSince
        override fun stop() = record.stop()
        override fun release() {
            if (Build.VERSION.SDK_INT >= 29 && callback != null) record.unregisterAudioRecordingCallback(callback)
            record.release()                               // also stops it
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
