package io.github.hamzax82ik.pocketmic.core

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Plays the laptop's part of the protocol so that tests can misbehave on purpose.
 * Shared by the tests on the PC and the tests on an Android device.
 */
class FakeReceiver(private val tlsContext: SSLContext, private val onHello: (Hello) -> ByteArray) : Closeable {
    private var server = listenSomewhere()
    private var accepting: Thread
    val port = server.localPort
    val hellos = CopyOnWriteArrayList<Hello>()
    val frames = CopyOnWriteArrayList<Frame>()
    val rawConnections = CopyOnWriteArrayList<Socket>()
    @Volatile var answerPings = true
    @Volatile var readAfterReady = true
    @Volatile private var current: SSLSocket? = null

    init { accepting = accept(server) }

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
            val tls = tlsContext.socketFactory.createSocket(raw, "x", 0, true) as SSLSocket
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
        accepting.join(5000)       // Linux gives the port back only when the waiting thread has returned
        cutConnection()
    }

    fun comeBack() {
        server = ServerSocket(port, 8, LOOPBACK)
        accepting = accept(server)
    }

    override fun close() = goOffline()

    companion object {
        /**
         * A port that the system never hands out by itself (those start at 32768). [goOffline] gives the
         * port back, and with an ordinary one, another test could get it before [comeBack].
         */
        private fun listenSomewhere(): ServerSocket {
            repeat(100) {
                try {
                    return ServerSocket((20_000..32_000).random(), 8, LOOPBACK)
                } catch (_: IOException) {
                    // In use. Try another one.
                }
            }
            throw IOException("No free port between 20000 and 32000.")
        }

        /** The IPv4 address, because Android's own loopback constant is the IPv6 one. */
        private val LOOPBACK: InetAddress = InetAddress.getByName("127.0.0.1")

        fun ready(hello: Hello, credential: String? = null): ByteArray = Messages.encode(
            MessageType.READY, Ready.serializer(), Ready(1, "Test laptop", "pcm16", hello.sampleRate, 1, 10, credential),
        )

        fun error(code: String, retry: Boolean): ByteArray =
            Messages.encode(MessageType.ERROR, ErrorInfo.serializer(), ErrorInfo(code, "Message for $code", retry))
    }
}
