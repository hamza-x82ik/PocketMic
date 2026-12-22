package io.github.hamzax82ik.pocketmic.core

import java.util.concurrent.CountDownLatch

sealed interface PairResult {
    class Paired(val receiverName: String, val credential: String) : PairResult
    class Failed(val message: String) : PairResult
}

/** Connects once, exchanges the pairing code for a credential and disconnects. The microphone stays off. */
fun pairOnce(
    connector: Connector, fingerprint: ByteArray, deviceId: String, deviceName: String, auth: AuthInfo,
): PairResult {
    val done = CountDownLatch(1)
    var credential: String? = null
    var name = "Laptop"
    var error: String? = null
    val session = MicSession(
        SessionConfig(fingerprint, deviceId, deviceName, auth, 48000, startMuted = true),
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
    return credential?.let { PairResult.Paired(name, it) }
        ?: PairResult.Failed(error ?: "The laptop did not send a credential.")
}
