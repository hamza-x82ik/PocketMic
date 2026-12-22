package io.github.hamzax82ik.pocketmic.core

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Message types from protocol/v1.md, section 3. */
object MessageType {
    const val HELLO = 1
    const val READY = 2
    const val AUDIO = 3
    const val MUTE = 4
    const val STOP = 5
    const val PING = 6
    const val ERROR = 7
}

class ProtocolException(message: String) : IOException(message)

class Frame(val type: Int, val payload: ByteArray)

const val MAX_FRAME_LENGTH = 8192

/** Reads length-prefixed frames. Handles frames that arrive in pieces or joined together. */
class FrameReader(input: InputStream) {
    private val data = DataInputStream(input)

    /** Returns null when the peer closed the connection between two frames. */
    fun read(): Frame? {
        val first = data.read()
        if (first < 0) return null
        // The length is unsigned, so it is checked as a Long before anything is allocated.
        val length = (first.toLong() shl 24) or
            (data.readUnsignedByte().toLong() shl 16) or
            data.readUnsignedShort().toLong()
        if (length !in 1..MAX_FRAME_LENGTH) throw ProtocolException("Invalid frame length $length")
        val type = data.readUnsignedByte()
        if (type !in 1..7) throw ProtocolException("Unknown message type $type")
        val payload = ByteArray(length.toInt() - 1)
        try {
            data.readFully(payload)
        } catch (_: EOFException) {
            throw EOFException("Connection closed inside a frame")
        }
        return Frame(type, payload)
    }
}

fun encodeFrame(type: Int, payload: ByteArray): ByteArray {
    require(payload.size < MAX_FRAME_LENGTH) { "Payload is too large" }
    return ByteBuffer.allocate(5 + payload.size).putInt(payload.size + 1).put(type.toByte()).put(payload).array()
}

/** Builds a complete AUDIO frame: header in big-endian, samples in little-endian. */
fun encodeAudioFrame(sequence: Int, sampleIndex: Long, samples: ShortArray): ByteArray {
    val buffer = ByteBuffer.allocate(5 + 12 + samples.size * 2)
    buffer.putInt(1 + 12 + samples.size * 2).put(MessageType.AUDIO.toByte())
    buffer.putInt(sequence).putLong(sampleIndex)
    buffer.order(ByteOrder.LITTLE_ENDIAN)
    for (sample in samples) buffer.putShort(sample)
    return buffer.array()
}
