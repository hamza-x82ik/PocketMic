package io.github.hamzax82ik.pocketmic.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The age of sound, with a clock that only the test moves. Times are in milliseconds. */
class BufferReaderTest {
    private var ms = 1000L
    private var waiting = 0
    private var newestAt: Long? = null
    private var takenSoFar = 0L
    private val source = object : SoundBuffer {
        override fun take(into: ShortArray, offset: Int, count: Int, wait: Boolean): Int {
            if (broken) return -6
            if (wait && waiting < count) { ms += (count - waiting) / 48; waiting = count }
            return minOf(waiting, count).also { waiting -= it; takenSoFar += it }
        }
        override fun recordedAt(sample: Long) = newestAt?.times(1_000_000)
    }
    private var broken = false
    private val reader = BufferReader(source) { ms * 1_000_000 }
    private val block = ShortArray(480)

    /** How long before now the sound may have been recorded. */
    private fun read(): Long {
        assertEquals(480, reader.read(block))
        return reader.recordedSince / 1_000_000
    }

    @Test
    fun `without a backlog the sound is as old as the read`() {
        newestAt = 1000
        assertEquals(1000, read())
        newestAt = 1010
        assertEquals(1010, read())
    }

    @Test
    fun `a backlog is as old as the last empty buffer`() {
        newestAt = 1000
        read()                                             // empty at 1000
        ms = 5000                                          // the phone was busy for four seconds
        waiting = 480 * 3 + 100
        newestAt = 4990                                    // what the device says does not help here
        repeat(3) { assertEquals(1000, read()) }
        assertEquals("the last one is partly from the backlog", 1000, read())
        newestAt = 5010
        assertEquals("the buffer was empty again", 5000 + 380 / 48, read())
    }

    @Test
    fun `the delay of the device is subtracted and never shrinks`() {
        newestAt = 970
        assertEquals(970, read())                          // 30 ms from the microphone to the buffer
        newestAt = 1009
        assertEquals("1 ms now, but 30 ms are possible", 980, read())
    }

    @Test
    fun `an unknown delay counts as 100 ms, and nonsense as 250 ms`() {
        assertEquals(900, read())
        newestAt = -50_000
        assertEquals(1010 - 250, read())
    }

    @Test
    fun `an error is passed on`() {
        broken = true
        assertEquals(-6, reader.read(block))
    }
}
