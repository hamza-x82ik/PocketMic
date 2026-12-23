package io.github.hamzax82ik.pocketmic.core

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

sealed interface PairResult {
    class Paired(val receiverName: String, val credential: String) : PairResult
    class Failed(val message: String) : PairResult
}

/**
 * Connects once, exchanges the pairing code for a credential and disconnects. The
 * microphone stays off. Blocks, but never longer than the time limit.
 */
fun pairOnce(
    connector: Connector, fingerprint: ByteArray, deviceId: String, deviceName: String, auth: AuthInfo,
    timeoutMs: Long = 20_000,
): PairResult {
    val done = CountDownLatch(1)
    var credential: String? = null
    var name = "Laptop"
    var error: String? = null
    val session = MicSession(
        SessionConfig(fingerprint, deviceId, deviceName, auth, 48000, startMuted = true, giveUpAfterMs = timeoutMs),
        connector,
        onState = {
            when (it) {
                is SessionState.Muted -> { name = it.receiverName; done.countDown() }
                is SessionState.Stopped -> { error = it.error; done.countDown() }
                else -> Unit
            }
        },
        onPaired = { credential = it },
    )
    session.start()
    done.await()
    session.stop()
    // Set before the first state is reported, so there is nothing to wait for.
    return credential?.let { PairResult.Paired(name, it) }
        ?: PairResult.Failed(error ?: "The laptop did not send a credential.")
}

/** Manual pairing, step 1: asks the laptop for its certificate fingerprint. Blocks, but never longer than the time limit. */
@Throws(IOException::class)
fun fetchFingerprint(connector: Connector, timeoutMs: Long = 10_000): ByteArray {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    val dial = Dial { (end - System.nanoTime()) / 1_000_000 }
    val done = CountDownLatch(1)
    // Closing the socket is the only way to stop a TLS handshake from outside.
    thread(name = "pocketmic-fingerprint", isDaemon = true) {
        if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) dial.cancel()
    }
    try {
        return PinnedTls.readFingerprint(dial.own(connector.connect(dial)))
    } finally {
        done.countDown()
    }
}
