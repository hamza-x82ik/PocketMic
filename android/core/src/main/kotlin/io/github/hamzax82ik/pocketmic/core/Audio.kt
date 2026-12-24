package io.github.hamzax82ik.pocketmic.core

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tanh

/** One 10 ms block of samples with its position in the stream. */
class AudioFrame(val sequence: Int, val sampleIndex: Long, val samples: ShortArray)

/**
 * Hands audio from the capture thread to the network thread. It holds at most
 * 100 ms. When the network is too slow the OLDEST audio is dropped, so the
 * listener never hears old speech later. The capture thread never waits.
 */
class AudioQueue(private val capacity: Int = 10, private val trace: Trace? = null) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val frames = ArrayDeque<AudioFrame>()
    private var sequence = 0
    private var sampleIndex = 0L
    private var woken = false

    var dropped = 0L
        private set

    fun offer(samples: ShortArray) = lock.withLock {
        if (frames.size == capacity) {
            trace?.add("lost", frames.first().sequence.toLong())
            frames.removeFirst()
            dropped++
        }
        trace?.add("queued", sequence.toLong(), frames.size + 1L)
        frames.addLast(AudioFrame(sequence++, sampleIndex, samples))
        sampleIndex += samples.size
        changed.signal()
    }

    /** Waits for a frame. Returns null after the timeout or after [wake]. */
    fun poll(timeoutMs: Long): AudioFrame? = lock.withLock {
        var left = timeoutMs * 1_000_000
        while (frames.isEmpty() && !woken && left > 0) left = changed.awaitNanos(left)
        woken = false
        frames.removeFirstOrNull()?.also { trace?.add("taken", it.sequence.toLong(), frames.size.toLong()) }
    }

    /** Makes a waiting [poll] return at once, for example after a mute. */
    fun wake() = lock.withLock {
        woken = true
        changed.signal()
    }

    fun clear() = lock.withLock { frames.clear() }

    /** Every connection starts counting from zero. */
    fun restart() = lock.withLock {
        frames.clear()
        sequence = 0
        sampleIndex = 0
    }
}

/**
 * Says how old the sound in a frame is. A frame is only an array of samples, so this note travels
 * beside it: it belongs to the recording thread as long as that thread delivers the frame.
 * [MicSession.offer] reads it there. Times are those of System.nanoTime().
 */
class FrameNote private constructor(
    /** No sample of the frame was recorded before this moment. */
    val recordedSince: Long,
) {
    /** The session's answer: a part of the frame is from before the last Unmute. */
    var tooOld = false

    companion object {
        private val ofThisThread = ThreadLocal<FrameNote?>()

        fun current(): FrameNote? = ofThisThread.get()

        /** Runs [deliver] with a note for its frame and returns the note. */
        fun with(recordedSince: Long, deliver: () -> Unit): FrameNote {
            val note = FrameNote(recordedSince)
            ofThisThread.set(note)
            try { deliver() } finally { ofThisThread.remove() }
            return note
        }
    }
}

/** Collects microphone reads of any size into complete 10 ms frames. */
class FrameAssembler(private val frameSize: Int, private val onFrame: (ShortArray) -> Unit) {
    private var frame = ShortArray(frameSize)
    private var filled = 0
    private var frameSince = 0L

    /** @param recordedSince no sample in [data] was recorded before this moment. */
    fun add(data: ShortArray, count: Int, recordedSince: Long = System.nanoTime()) {
        var offset = 0
        while (offset < count) {
            // The oldest sample decides for the whole frame.
            if (filled == 0 || recordedSince - frameSince < 0) frameSince = recordedSince
            val n = minOf(count - offset, frameSize - filled)
            data.copyInto(frame, filled, offset, offset + n)
            filled += n
            offset += n
            if (filled == frameSize) {
                val complete = frame
                val tooOld = FrameNote.with(frameSince) { onFrame(complete) }.tooOld
                // Only the beginning, from an earlier read, is too old. Begin again with this read.
                if (tooOld && frameSince != recordedSince) offset = 0
                frame = ShortArray(frameSize)
                filled = 0
            }
        }
    }
}

object Loudness {
    /** Changes the volume in place. Loud peaks are bent smoothly instead of cut off. */
    fun applyGain(samples: ShortArray, gainDb: Float) {
        if (gainDb == 0f) return
        val gain = 10f.pow(gainDb / 20)
        for (i in samples.indices) samples[i] = (softLimit(samples[i] * gain / 32768f) * 32767f).toInt().toShort()
    }

    private fun softLimit(v: Float): Float {
        val knee = 0.8f
        val a = abs(v)
        if (a <= knee) return v
        val limited = knee + (1 - knee) * tanh((a - knee) / (1 - knee))
        return if (v < 0) -limited else limited
    }

    /** Peak level in dB: 0 is the loudest possible value, -100 is silence. */
    fun peakDb(samples: ShortArray): Float {
        val peak = samples.maxOfOrNull { abs(it.toInt()) } ?: 0
        return if (peak == 0) -100f else 20 * log10(peak / 32768f)
    }
}
