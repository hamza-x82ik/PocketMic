package io.github.hamzax82ik.pocketmic.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val fingerprint = ByteArray(32) { it.toByte() }

    /** Answers like the Windows receiver, following protocol/v1.md, section 8. */
    private fun laptop(print: ByteArray, tcpPort: Int, ignoreFirst: Int = 0, spoilNonce: Boolean = false): DatagramSocket {
        val socket = DatagramSocket(0, loopback)
        thread(isDaemon = true) {
            var ignored = 0
            try {
                while (true) {
                    val packet = DatagramPacket(ByteArray(100), 100).also { socket.receive(it) }
                    val data = packet.data.copyOf(packet.length)
                    val nonce = data.copyOfRange(6, 22)
                    val proof = MessageDigest.getInstance("SHA-256").digest(print + nonce)
                    if (data.size != 54 || !data.copyOfRange(22, 54).contentEquals(proof) || ignored++ < ignoreFirst) continue
                    if (spoilNonce) nonce[0]++
                    val reply = "PMIC1!".encodeToByteArray() + nonce + byteArrayOf((tcpPort shr 8).toByte(), tcpPort.toByte())
                    socket.send(DatagramPacket(reply, reply.size, packet.socketAddress))
                }
            } catch (_: java.io.IOException) {
            }
        }
        return socket
    }

    private fun find(at: DatagramSocket) = Discovery.find(fingerprint, at.localPort, listOf(loopback), timeoutMs = 900)

    @Test
    fun `finds the paired laptop and its port, even if the first packet is lost`() {
        laptop(fingerprint, 45678, ignoreFirst = 1).use {
            val found = find(it)!!
            assertEquals(45678, found.port)
            assertEquals(loopback.hostAddress, found.host)
        }
    }

    @Test
    fun `other laptops and replayed answers are ignored`() {
        laptop(ByteArray(32), 1).use { assertNull(find(it)) }
        laptop(fingerprint, 1, spoilNonce = true).use { assertNull(find(it)) }
    }

    @Test
    fun `connector remembers an address only after the laptop has proved who it is`() {
        val seen = CopyOnWriteArrayList<Pair<String, Int>>()
        ServerSocket(0, 8, loopback).use { server ->
            val connector = WifiConnector(listOf("127.0.0.1"), server.localPort, fingerprint) { host, port -> seen += host to port }
            connector.connect(Dial()).close()
            assertTrue("an open port alone proves nothing", seen.isEmpty())
            connector.confirmed()
            assertEquals(listOf("127.0.0.1" to server.localPort), seen)
        }
    }
}
