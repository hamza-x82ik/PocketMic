package io.github.hamzax82ik.pocketmic.core

/**
 * Notes when something happened, for the search for lost sound. Only the test program makes one, the
 * app never does. It holds times and counts, but no sound, names, addresses or codes. When it is
 * full, it stops: only the beginning of a session is interesting.
 *
 * @param cpuTime the computing time of the current thread in nanoseconds. Compared with the clock, it
 *   tells work from waiting.
 */
class Trace(private val capacity: Int = 5000, private val cpuTime: () -> Long = { 0 }) {
    private class Note(val at: Long, val cpu: Long, val thread: String, val what: String, val number: Long, val extra: Long)

    private val notes = ArrayList<Note>(capacity)

    @Synchronized
    fun add(what: String, number: Long = 0, extra: Long = 0) {
        if (notes.size < capacity) notes += Note(System.nanoTime(), cpuTime(), Thread.currentThread().name, what, number, extra)
    }

    /** One line for each note: clock, computing time, thread, event, two numbers. */
    @Synchronized
    fun lines() = notes.map { "${it.at} ${it.cpu} ${it.thread} ${it.what} ${it.number} ${it.extra}" }
}
