package io.github.hamzax82ik.pocketmic.core

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** A new throwaway certificate, created by the JDK's keytool. Nothing is kept in the repository. */
class TestIdentity {
    val context: SSLContext
    val fingerprint: ByteArray

    init {
        val folder = Files.createTempDirectory("pocketmic-test").toFile()
        val file = File(folder, "test.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val process = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "t", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=Test",
            "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "testing",
        ).redirectErrorStream(true).start()
        process.inputStream.use { it.copyTo(java.io.OutputStream.nullOutputStream()) }.let { }
        check(process.waitFor(20, TimeUnit.SECONDS) && process.exitValue() == 0)
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "testing".toCharArray()) } }
        folder.deleteRecursively()
        fingerprint = Fingerprint.of(store.getCertificate("t").encoded)
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, "testing".toCharArray())
        context = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
    }
}

/** Plays the laptop's part of the protocol so that tests can misbehave on purpose. */
class FakeReceiver(private val identity: TestIdentity, private val onHello: (Hello) -> ByteArray) : Closeable {
    private var server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    val port = server.localPort
    val hellos = CopyOnWriteArrayList<Hello>()
    val frames = CopyOnWriteArrayList<Frame>()
    val rawConnections = CopyOnWriteArrayList<Socket>()
    @Volatile var answerPings = true
    @Volatile var readAfterReady = true
    @Volatile private var current: SSLSocket? = null

    init { accept(server) }

    private fun accept(on: ServerSocket) = thread(isDaemon = true) {
        try {
            while (true) {
                val raw = on.accept()
                rawConnections += raw
                thread(isDaemon = true) { serve(raw) }
            }
        } catch (_: IOException) {
        }
    }

    private fun serve(raw: Socket) {
        try {
            val tls = identity.context.socketFactory.createSocket(raw, "x", 0, true) as SSLSocket
            tls.useClientMode = false
            val reader = FrameReader(tls.inputStream)
            val hello = Messages.decode(Hello.serializer(), reader.read() ?: return)
            hellos += hello
            current = tls
            tls.outputStream.write(onHello(hello))
            while (readAfterReady) {
                val frame = reader.read() ?: return
                frames += frame
                if (frame.type == MessageType.PING && answerPings) {
                    val ping = Messages.decode(Ping.serializer(), frame)
                    if (ping.reply) tls.outputStream.write(Messages.encode(MessageType.PING, Ping.serializer(), Ping(ping.id, false)))
                }
            }
        } catch (_: IOException) {
        }
    }

    fun send(frame: ByteArray) = current!!.outputStream.write(frame)
    fun cutConnection() = rawConnections.forEach { it.close() }

    /** Stops accepting, like a laptop that went away. */
    fun goOffline() {
        server.close()
        cutConnection()
    }

    fun comeBack() {
        server = ServerSocket(port, 8, InetAddress.getLoopbackAddress())
        accept(server)
    }

    override fun close() = goOffline()

    companion object {
        fun ready(hello: Hello, credential: String? = null): ByteArray = Messages.encode(
            MessageType.READY, Ready.serializer(), Ready(1, "Test laptop", "pcm16", hello.sampleRate, 1, 10, credential),
        )

        fun error(code: String, retry: Boolean): ByteArray =
            Messages.encode(MessageType.ERROR, ErrorInfo.serializer(), ErrorInfo(code, "Message for $code", retry))
    }
}
