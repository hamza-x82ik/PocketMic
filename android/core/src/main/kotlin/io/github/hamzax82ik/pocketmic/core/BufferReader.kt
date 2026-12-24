package io.github.hamzax82ik.pocketmic.core

/** A source that goes on recording into a buffer of its own while nobody reads, such as Android's AudioRecord. */
interface SoundBuffer {
    /**
     * Moves samples out of the buffer. With [wait] it waits until all of them have arrived. Without,
     * it takes what is there, possibly nothing. Returns how many, or a negative number after an error.
     */
    fun take(into: ShortArray, offset: Int, count: Int, wait: Boolean): Int

    /** When this sample, counted from the start, was recorded (System.nanoTime). Null if the device does not say. */
    fun recordedAt(sample: Long): Long?
}

/**
 * Reads a [SoundBuffer] and knows how old the sound can be at most.
 *
 * The moment at which a read returns says little: if the phone was busy, the buffer still holds
 * sound from before, perhaps from a time when the user was muted. When the buffer is full, Android
 * even keeps the old sound and throws the new one away. So its size is no limit for the age either.
 *
 * What does prove something is an empty buffer. Everything that comes out later went in later.
 * On its way from the microphone into the buffer, sound needs a moment too. That delay is subtracted.
 */
class BufferReader(private val source: SoundBuffer, private val now: () -> Long = System::nanoTime) {
    private var emptyAt = now()
    private var taken = 0L
    private var delay: Long? = null

    /** Nothing from the last [read] was recorded before this moment. */
    var recordedSince = emptyAt
        private set

    /** Call this just before the recording starts. */
    fun started() { emptyAt = now() }

    /** Waits until [into] is full. Returns the number of samples, or a negative number after an error. */
    fun read(into: ShortArray): Int {
        val asked = now()
        val first = taken
        var since = emptyAt
        var count = source.take(into, 0, into.size, wait = false)
        if (count < 0) return count
        if (count < into.size) {
            // Less than wanted, so nothing is left in the buffer.
            if (count == 0) since = asked
            emptyAt = asked
            val rest = source.take(into, count, into.size - count, wait = true)
            if (rest < 0) return rest
            count += rest
        }
        taken += count
        recordedSince = since - delayBefore(since, first)
        return count
    }

    /** The longest delay seen so far, because one that is too short could let muted sound through. */
    private fun delayBefore(since: Long, sample: Long): Long {
        source.recordedAt(sample)?.let { delay = maxOf(delay ?: 0, minOf(since - it, MAX_DELAY_NS)) }
        return delay ?: UNKNOWN_DELAY_NS
    }

    companion object {
        /** For a phone that cannot tell its delay. */
        const val UNKNOWN_DELAY_NS = 100_000_000L

        /** A device that reports nonsense must not swallow the first words after every Unmute. */
        const val MAX_DELAY_NS = 250_000_000L
    }
}
