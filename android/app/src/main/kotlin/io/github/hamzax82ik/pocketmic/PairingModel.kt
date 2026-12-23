package io.github.hamzax82ik.pocketmic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import io.github.hamzax82ik.pocketmic.core.AuthInfo
import io.github.hamzax82ik.pocketmic.core.Connector
import io.github.hamzax82ik.pocketmic.core.DEFAULT_PORT
import io.github.hamzax82ik.pocketmic.core.PairResult
import io.github.hamzax82ik.pocketmic.core.fetchFingerprint
import io.github.hamzax82ik.pocketmic.core.pairOnce
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything the pairing screen remembers. Android destroys and rebuilds the screen
 * when the phone is turned, but it keeps a ViewModel. So a running pairing and the
 * typed text survive the rotation.
 */
internal class PairingModel : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    /** Counts successful pairings. The screen loads the stored laptop again when it changes. */
    var paired by mutableIntStateOf(0)
        private set

    var manual by mutableStateOf(false)
    var overBluetooth by mutableStateOf(false)
    var host by mutableStateOf("")
    var port by mutableStateOf(DEFAULT_PORT.toString())
    var code by mutableStateOf("")
    var fingerprint by mutableStateOf<ByteArray?>(null)

    /** Manual pairing, step 1. Takes at most 10 seconds. */
    fun lookUp(connector: Connector) = work {
        try {
            fingerprint = withContext(Dispatchers.IO) { fetchFingerprint(connector) }
        } catch (_: IOException) {
            error = "The laptop did not answer. Check the address, and that both are on the same network."
        }
    }

    /**
     * Takes at most 20 seconds. The result is stored on the background thread, before
     * anything else can happen: the laptop already relies on it at that moment.
     */
    fun pair(
        store: PairingStore, connector: Connector, print: ByteArray, auth: AuthInfo, transport: Transport,
        hosts: List<String>, portNumber: Int, bluetoothAddress: String?,
    ) = work {
        error = withContext(Dispatchers.IO) {
            when (val result = pairOnce(connector, print, store.deviceId, store.deviceName, auth)) {
                is PairResult.Failed -> result.message
                is PairResult.Paired -> {
                    store.transport = transport
                    val laptop = PairedLaptop(result.receiverName, hosts, portNumber, print, result.credential, bluetoothAddress)
                    if (store.save(laptop)) null else "The phone could not store the pairing. Free some space and pair again."
                }
            }
        }
        if (error == null) {
            fingerprint = null
            manual = false
            paired++
        }
    }

    private fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() = scope.cancel()
}
