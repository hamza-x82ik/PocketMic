package io.github.hamzax82ik.pocketmic.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** Opens the raw connection. There is one implementation for Wi-Fi and one for Bluetooth. */
fun interface Connector {
    /** May block. Everything that blocks must first be given to [Dial.own], so that it can be cancelled. */
    @Throws(IOException::class)
    fun connect(dial: Dial): Socket

    /** Called when the last connection has proved to be the paired laptop. Before that it is only a guess. */
    fun confirmed() = Unit
}

/**
 * One attempt to connect. The session keeps it while [Connector.connect] is still
 * blocking, so Stop and the 60 second limit can close whatever it is waiting for.
 */
class Dial(private val remaining: () -> Long = { Long.MAX_VALUE }) {
    private val owned = mutableListOf<Closeable>()
    private var cancelled = false

    /** Time until the session gives up. An attempt must not take longer. */
    val remainingMs: Long get() = remaining()

    /** Registers something to close on [cancel]. After a cancel it is closed at once. */
    @Throws(IOException::class)
    fun <T : Closeable> own(resource: T): T {
        val tooLate = synchronized(this) {
            if (!cancelled) owned += resource
            cancelled
        }
        if (tooLate) {
            closeQuietly(resource)
            throw IOException("The attempt was cancelled")
        }
        return resource
    }

    fun cancel() {
        val resources = synchronized(this) {
            cancelled = true
            owned.toList().also { owned.clear() }
        }
        resources.forEach(::closeQuietly)
    }

    private fun closeQuietly(resource: Closeable) {
        try {
            resource.close()
        } catch (_: IOException) {
        }
    }
}

/** Tries the known laptop addresses one after the other. */
class TcpConnector(private val hosts: List<String>, private val port: Int) : Connector {
    override fun connect(dial: Dial): Socket {
        var failure: IOException? = null
        for (host in hosts) {
            val timeout = minOf(CONNECT_TIMEOUT_MS, dial.remainingMs)
            if (timeout <= 0) break
            val socket = dial.own(Socket())
            try {
                socket.tcpNoDelay = true
                // A small send buffer keeps old speech from piling up inside the phone.
                socket.sendBufferSize = 16 * 1024
                socket.connect(InetSocketAddress(host, port), timeout.toInt())
                return socket
            } catch (e: IOException) {
                socket.close()
                failure = e
            }
        }
        throw failure ?: IOException("No laptop address is known")
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 3000L
    }
}

/**
 * Makes a pair of streams look like a Socket, because Java's TLS code wants one.
 * Used for Bluetooth, whose sockets are not java.net.Sockets.
 */
class StreamSocket(
    private val input: InputStream,
    private val output: OutputStream,
    private val onClose: Closeable,
) : Socket() {
    @Volatile private var closed = false

    override fun getInputStream() = input
    override fun getOutputStream() = output
    override fun isConnected() = true
    override fun isBound() = true
    override fun isClosed() = closed
    override fun isInputShutdown() = closed
    override fun isOutputShutdown() = closed
    override fun getInetAddress(): InetAddress = InetAddress.getByAddress("pocketmic", byteArrayOf(0, 0, 0, 0))
    override fun getPort() = 0
    override fun setTcpNoDelay(on: Boolean) = Unit
    override fun getTcpNoDelay() = true
    override fun setSoTimeout(timeout: Int) = Unit
    override fun getSoTimeout() = 0
    override fun shutdownInput() = Unit
    override fun shutdownOutput() = Unit
    override fun close() {
        if (closed) return
        closed = true
        onClose.close()
    }
}

/** The laptop presented a certificate other than the one stored while pairing. */
class WrongReceiverException : IOException("This is not the paired laptop, or it was reinstalled. Pair again.")

object PinnedTls {
    /** Starts TLS and accepts only the certificate with this fingerprint. */
    fun open(raw: Socket, fingerprint: ByteArray): SSLSocket {
        val trust = PinningTrustManager(fingerprint)
        val tls = wrap(raw, trust)
        try {
            tls.startHandshake()
        } catch (e: SSLException) {
            raw.close()
            if (trust.offered != null && !trust.matched) throw WrongReceiverException()
            throw e
        }
        // Checked again here, so that safety does not depend on the TLS library calling us.
        val certificate = tls.session.peerCertificates.first().encoded
        if (!Fingerprint.of(certificate).contentEquals(fingerprint)) {
            raw.close()
            throw WrongReceiverException()
        }
        return tls
    }

    /**
     * Manual pairing, step 1: reads the certificate fingerprint so the user can
     * compare it. The handshake is always aborted, so nothing is ever sent.
     */
    fun readFingerprint(raw: Socket): ByteArray = raw.use {
        val trust = PinningTrustManager(null)
        try {
            wrap(raw, trust).startHandshake()
        } catch (e: SSLException) {
            return trust.offered ?: throw e
        }
        throw IOException("The laptop did not present a certificate")
    }

    private fun wrap(raw: Socket, trust: X509TrustManager): SSLSocket {
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trust), SecureRandom())
        val tls = context.socketFactory.createSocket(raw, "pocketmic", raw.port, true) as SSLSocket
        tls.enabledProtocols = tls.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
        tls.useClientMode = true
        return tls
    }

    /** Ignores names and authorities on purpose. The exact certificate is the identity. */
    private class PinningTrustManager(private val expected: ByteArray?) : X509TrustManager {
        var offered: ByteArray? = null
        var matched = false

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val fingerprint = Fingerprint.of(chain.first().encoded)
            offered = fingerprint
            matched = expected != null && fingerprint.contentEquals(expected)
            if (!matched) throw CertificateException("Certificate does not match the paired laptop")
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            throw CertificateException("Not a server")

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
