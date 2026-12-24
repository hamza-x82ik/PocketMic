import io.github.hamzax82ik.pocketmic.core.*
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.sin
import kotlin.system.exitProcess

/**
 * Development tool. It uses the same code as the phone app to connect to a real
 * receiver, but sends a synthetic 1020 Hz tone at -20 dB instead of a microphone.
 * A frame of 10 ms holds 10.2 waves, so even one lost frame is audible as a jump.
 *
 * Usage: sender-cli PAIRING_URI SECONDS [RATE] [--mute-at S] [--unmute-at S] [--host H] [--trace FILE]
 * --trace writes down when everything happened, see tests/e2e/startup.mjs.
 */
fun main(args: Array<String>) {
    fun option(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    val offer = args.getOrNull(0)?.let { PairingOffer.parse(it) }
    val seconds = args.getOrNull(1)?.toIntOrNull()
    if (offer == null || seconds == null) {
        System.err.println("Usage: sender-cli PAIRING_URI SECONDS [RATE] [--mute-at S] [--unmute-at S] [--host H] [--trace FILE]")
        exitProcess(2)
    }
    val rate = args.getOrNull(2)?.toIntOrNull() ?: 48000
    val muteAt = option("--mute-at")?.toInt()
    val unmuteAt = option("--unmute-at")?.toInt()
    val hosts = option("--host")?.let { listOf(it) } ?: offer.hosts

    val traceFile = option("--trace")?.let(::File)
    val threads = ManagementFactory.getThreadMXBean()
    val trace = traceFile?.let { Trace { threads.currentThreadCpuTime } }

    // The session must not wait for the text output. The app hands its states over in the same way.
    val printer = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }

    // In the app, the thread of the microphone has a high priority too.
    Thread.currentThread().priority = Thread.MAX_PRIORITY

    val failed = AtomicBoolean()
    val session = MicSession(
        SessionConfig(offer.fingerprint, "sender-cli", "Test sender", AuthInfo("token", offer.token), rate),
        TcpConnector(hosts, offer.port),
        onState = {
            printer.execute { println("STATE $it") }
            if (it is SessionState.Stopped && it.error != null) failed.set(true)
        },
        trace = trace,
    )
    trace?.add("start", System.currentTimeMillis())
    session.start()

    val frameSize = rate / 100
    val start = System.nanoTime()
    var sample = 0L
    var lateMs = 0L
    // The end-to-end test compares these moments with what the receiver played.
    fun event(name: String) {
        val now = System.currentTimeMillis()
        printer.execute { println("EVENT $name $now") }
    }
    for (frame in 0 until seconds * 100) {
        val due = start + frame * 10_000_000L
        while (System.nanoTime() < due) LockSupport.parkNanos(due - System.nanoTime())
        lateMs = maxOf(lateMs, (System.nanoTime() - due) / 1_000_000)
        trace?.add("due", frame.toLong(), System.nanoTime() - due)
        if (failed.get()) break
        if (frame == muteAt?.times(100)) { session.setMuted(true); event("mute") }
        if (frame == unmuteAt?.times(100)) { event("unmute"); session.setMuted(false) }
        session.offer(ShortArray(frameSize) { (3276.8 * sin(2 * PI * 1020 * (sample++) / rate)).toInt().toShort() })
    }
    event("end")
    val stats = session.stats
    printer.submit { println("SENT frames=${stats.framesSent} dropped=${stats.framesDropped} rttMs=${stats.roundTripMs} connections=${stats.connections} lateMs=$lateMs") }
    session.stop()
    Thread.sleep(700)
    printer.shutdown()
    printer.awaitTermination(2, TimeUnit.SECONDS)      // every line has to be out
    if (traceFile != null && trace != null) {
        val pauses = ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionTime }
        traceFile.writeText((trace.lines() + "gcMs $pauses" + "cores ${Runtime.getRuntime().availableProcessors()}").joinToString("\n"))
    }
    exitProcess(if (failed.get()) 1 else 0)
}
