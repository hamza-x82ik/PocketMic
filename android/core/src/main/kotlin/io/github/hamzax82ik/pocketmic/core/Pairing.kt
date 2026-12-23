package io.github.hamzax82ik.pocketmic.core

import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64

const val DEFAULT_PORT = 8765

/** What a pairing QR code contains (protocol/v1.md, section 7). */
class PairingOffer(
    val hosts: List<String>,
    val port: Int,
    val fingerprint: ByteArray,
    val token: String,
    val bluetoothAddress: String?,
    val receiverName: String,
) {
    companion object {
        /** Returns null if the text is not a valid Duovaaz code. */
        fun parse(text: String): PairingOffer? {
            // Part of protocol 1. It keeps the project's first name, so that old and new versions pair.
            val prefix = "pocketmic://pair?"
            if (!text.startsWith(prefix) || text.length > 2000) return null
            return try {
                val values = text.removePrefix(prefix).split('&')
                    .map { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
                    .groupBy({ it.first }, { it.second })
                val fingerprint = Base64.getUrlDecoder().decode(values.getValue("f").single())
                val token = values.getValue("t").single()
                val port = values.getValue("p").single().toInt()
                val bluetooth = values["b"]?.single()
                if (values["v"]?.single() != "1" || fingerprint.size != 32 || port !in 1..65535) return null
                if (Base64.getUrlDecoder().decode(token).size < 16) return null
                if (bluetooth != null && !bluetooth.matches(Regex("[0-9A-F]{12}"))) return null
                PairingOffer(
                    values["h"].orEmpty(), port, fingerprint, token,
                    bluetooth?.chunked(2)?.joinToString(":"),
                    values["n"]?.firstOrNull()?.take(40) ?: "Laptop",
                )
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: NoSuchElementException) {
                null
            }
        }
    }
}

object Fingerprint {
    fun of(certificate: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(certificate)

    /** The same grouping the laptop shows, so both can be compared by eye. */
    fun format(fingerprint: ByteArray): String =
        fingerprint.joinToString("") { "%02X".format(it) }.chunked(4).joinToString(" ")
}
