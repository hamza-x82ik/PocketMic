package io.github.hamzax82ik.pocketmic.core

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private val fixtures = Json.parseToJsonElement(File(System.getProperty("fixtures")).readText()).jsonObject
    private val frames = fixtures.getValue("frames").jsonArray.map { it.jsonObject }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.bytes() = text("hex").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun fixture(name: String) = frames.single { it.text("name") == name }

    /** Delivers at most 7 bytes per read, like a slow network. */
    private class Trickle(data: ByteArray) : FilterInputStream(ByteArrayInputStream(data)) {
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(7, len))
    }

    @Test
    fun `every shared fixture is read and encoded identically`() {
        for (f in frames) {
            val frame = FrameReader(Trickle(f.bytes())).read()!!
            assertEquals(f.text("name"), f.getValue("type").jsonPrimitive.int, frame.type)
            assertArrayEquals(f.text("name"), f.bytes(), encodeFrame(frame.type, frame.payload))
        }
    }

    @Test
    fun `audio fixtures match the encoder, including sequence wrap`() {
        for (f in frames.filter { it.text("name").startsWith("audio") }) {
            val body = ByteBuffer.wrap(f.bytes(), 17, f.bytes().size - 17).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val samples = ShortArray(body.remaining()).also { body.get(it) }
            assertEquals(f.getValue("samples").jsonPrimitive.int, samples.size)
            val encoded = encodeAudioFrame(
                f.getValue("sequence").jsonPrimitive.long.toInt(), f.getValue("sampleIndex").jsonPrimitive.long, samples,
            )
            assertArrayEquals(f.text("name"), f.bytes(), encoded)
        }
    }

    @Test
    fun `hello fixture decodes and never prints its secret`() {
        val hello = Messages.decode(Hello.serializer(), FrameReader(fixture("hello").bytes().inputStream()).read()!!)
        assertEquals("Téléphone", hello.deviceName)
        assertEquals("code", hello.auth.kind)
        assertFalse(hello.toString().contains("123456"))
    }

    @Test
    fun `invalid lengths, unknown types and cut frames are rejected`() {
        for (f in fixtures.getValue("invalid").jsonArray) {
            assertThrows(ProtocolException::class.java) { FrameReader(f.jsonObject.bytes().inputStream()).read() }
        }
        assertThrows(ProtocolException::class.java) { FrameReader(byteArrayOf(0, 0, 0, 1, 9).inputStream()).read() }
        val ping = fixture("ping").bytes()
        assertThrows(EOFException::class.java) { FrameReader(ping.copyOf(3).inputStream()).read() }
        assertThrows(EOFException::class.java) { FrameReader(ping.copyOf(9).inputStream()).read() }
        val joined = FrameReader((ping + fixture("mute_on").bytes()).inputStream())
        assertEquals(MessageType.PING, joined.read()!!.type)
        assertEquals(MessageType.MUTE, joined.read()!!.type)
        assertNull(joined.read())
    }

    @Test
    fun `pairing code is parsed and bad ones are refused`() {
        val f = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
        val t = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))
        val good = "pocketmic://pair?v=1&h=192.0.2.10&h=192.0.2.20&p=8765&f=$f&t=$t&b=0A1B2C3D4E5F&n=My%20Laptop"
        val offer = PairingOffer.parse(good)!!
        assertEquals(listOf("192.0.2.10", "192.0.2.20"), offer.hosts)
        assertEquals("0A:1B:2C:3D:4E:5F", offer.bluetoothAddress)
        assertEquals("My Laptop", offer.receiverName)
        assertEquals(31, offer.fingerprint[31].toInt())
        assertNotNull(PairingOffer.parse(good.replace("&b=0A1B2C3D4E5F", "")))
        for (bad in listOf(
            "https://example.com", good.replace("v=1", "v=2"), good.replace(f, "AAAA"), good.replace("&t=$t", "&t=AAAA"),
            good.replace("p=8765", "p=99999"), good.replace("&t=$t", ""), good.replace("0A1B", "zz"), good.replace(f, "%%%"),
        )) assertNull(bad, PairingOffer.parse(bad))
    }

    @Test
    fun `queue drops the oldest audio and shows the gap`() {
        val queue = AudioQueue(10)
        repeat(15) { queue.offer(ShortArray(480) { _ -> it.toShort() }) }
        assertEquals(5, queue.dropped)
        val first = queue.poll(0)!!
        assertEquals(5, first.sequence)
        assertEquals(5 * 480L, first.sampleIndex)
        assertEquals(5, first.samples[0].toInt())
        queue.restart()
        assertNull(queue.poll(1))
        queue.offer(ShortArray(480))
        assertEquals(0, queue.poll(0)!!.sequence)
    }

    @Test
    fun `partial microphone reads become complete frames`() {
        val out = mutableListOf<ShortArray>()
        val assembler = FrameAssembler(480) { out += it }
        val source = ShortArray(4800) { it.toShort() }
        var position = 0
        for (size in generateSequence(1) { (it * 7) % 611 + 1 }) {
            val n = minOf(size, source.size - position)
            if (n == 0) break
            assembler.add(source.copyOfRange(position, position + n), n)
            position += n
        }
        assertEquals(10, out.size)
        assertArrayEquals(source, out.flatMap { it.toList() }.toShortArray())
    }

    @Test
    fun `gain is accurate and never wraps around`() {
        val quiet = shortArrayOf(1000, -1000)
        Loudness.applyGain(quiet, 6.0206f)
        assertEquals(2000.0, quiet[0].toDouble(), 2.0)
        assertEquals(-2000.0, quiet[1].toDouble(), 2.0)
        val loud = shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE)
        Loudness.applyGain(loud, 30f)
        assertTrue(loud[0] > 32000 && loud[1] < -32000)
        assertEquals(-100f, Loudness.peakDb(ShortArray(10)))
        assertEquals(-6.02f, Loudness.peakDb(shortArrayOf(16384)), 0.01f)
    }
}
