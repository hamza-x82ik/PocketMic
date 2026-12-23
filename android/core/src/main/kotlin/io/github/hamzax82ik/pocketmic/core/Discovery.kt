package io.github.hamzax82ik.pocketmic.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

/** Finds the paired laptop again after its address changed (protocol/v1.md, section 8). */
object Discovery {
    private val question = "PMIC1?".encodeToByteArray()
    private val answer = "PMIC1!".encodeToByteArray()

    class Found(val host: String, val port: Int)

    /** Asks every local network. Returns null if the laptop does not answer in time. */
    fun find(
        fingerprint: ByteArray,
        port: Int,
        targets: List<InetAddress> = broadcastAddresses(),
        timeoutMs: Int = 1200,
        dial: Dial = Dial(),
    ): Found? {
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val proof = MessageDigest.getInstance("SHA-256").digest(fingerprint + nonce)
        val packet = question + nonce + proof
        dial.own(DatagramSocket()).use { socket ->
            socket.broadcast = true
            val end = System.nanoTime() + minOf(timeoutMs.toLong(), dial.remainingMs) * 1_000_000L
            // UDP packets can get lost, so the question is repeated.
            while (true) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) return null
                for (target in targets) {
                    try {
                        socket.send(DatagramPacket(packet, packet.size, target, port))
                    } catch (_: IOException) {
                        // This network does not allow broadcasts. Another one may.
                    }
                }
                socket.soTimeout = minOf(left, 300).toInt().coerceAtLeast(1)
                try {
                    val reply = DatagramPacket(ByteArray(64), 64)
                    socket.receive(reply)
                    parse(reply.data.copyOf(reply.length), nonce)?.let { return Found(reply.address.hostAddress!!, it) }
                } catch (_: SocketTimeoutException) {
                }
            }
        }
    }

    private fun parse(data: ByteArray, nonce: ByteArray): Int? {
        if (data.size != 24 || !data.copyOf(6).contentEquals(answer)) return null
        if (!data.copyOfRange(6, 22).contentEquals(nonce)) return null
        return ((data[22].toInt() and 0xFF) shl 8) or (data[23].toInt() and 0xFF)
    }

    private fun broadcastAddresses(): List<InetAddress> =
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .mapNotNull { it.broadcast }
}

/** Connects to the last known address. If that fails it searches the local network. */
class WifiConnector(
    private val hosts: List<String>,
    private val port: Int,
    private val fingerprint: ByteArray,
    /** Called only after the laptop has proved who it is. */
    private val onConfirmed: (host: String, port: Int) -> Unit,
) : Connector {
    private var known = hosts to port
    private var latest: Pair<String, Int>? = null

    override fun connect(dial: Dial): Socket {
        val (knownHosts, knownPort) = known
        val failure = try {
            return open(knownHosts.take(1), knownPort, dial)
        } catch (e: IOException) {
            e
        }
        Discovery.find(fingerprint, knownPort, dial = dial)?.let { return open(listOf(it.host), it.port, dial) }
        val others = knownHosts.drop(1)
        if (others.isEmpty()) throw failure
        return open(others, knownPort, dial)
    }

    private fun open(candidates: List<String>, port: Int, dial: Dial): Socket {
        val socket = TcpConnector(candidates, port).connect(dial)
        latest = socket.inetAddress.hostAddress!! to port
        return socket
    }

    override fun confirmed() {
        val (host, port) = latest ?: return
        known = (listOf(host) + known.first.filter { it != host }) to port
        onConfirmed(host, port)
    }
}
