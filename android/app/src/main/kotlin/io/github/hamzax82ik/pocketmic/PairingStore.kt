package io.github.hamzax82ik.pocketmic

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class Transport { WIFI, BLUETOOTH }

/** The one paired laptop. */
class PairedLaptop(
    val name: String,
    val hosts: List<String>,
    val port: Int,
    val fingerprint: ByteArray,
    val credential: String,
    val bluetoothAddress: String?,
)

/** Stores settings and the paired laptop. The credential is encrypted with an Android Keystore key. */
class PairingStore(context: Context) {
    // This name and KEY_NAME are older than the name Duovaaz. New ones would forget the paired laptop.
    private val prefs = context.applicationContext.getSharedPreferences("pocketmic", Context.MODE_PRIVATE)

    val deviceId: String
        get() = prefs.getString("deviceId", null)
            ?: UUID.randomUUID().toString().also { prefs.edit { putString("deviceId", it) } }

    val deviceName: String get() = Build.MODEL ?: "Phone"

    var transport: Transport
        get() = if (prefs.getString("transport", null) == "BLUETOOTH") Transport.BLUETOOTH else Transport.WIFI
        set(value) = prefs.edit { putString("transport", value.name) }

    var gainDb: Float
        get() = prefs.getFloat("gainDb", 0f)
        set(value) = prefs.edit { putFloat("gainDb", value) }

    var noiseSuppression: Boolean
        get() = prefs.getBoolean("noiseSuppression", false)
        set(value) = prefs.edit { putBoolean("noiseSuppression", value) }

    /** Bluetooth has less room, so it uses speech quality unless the user asks for more. */
    var highQualityBluetooth: Boolean
        get() = prefs.getBoolean("highQualityBluetooth", false)
        set(value) = prefs.edit { putBoolean("highQualityBluetooth", value) }

    fun load(): PairedLaptop? {
        val fingerprint = try {
            Base64.decode(prefs.getString("fingerprint", null) ?: return null, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (fingerprint.size != 32) return null            // damaged: the phone has to pair again
        val credential = prefs.getString("credential", null)?.let { decrypt(it) } ?: return null
        return PairedLaptop(
            prefs.getString("name", null) ?: "Laptop",
            prefs.getString("hosts", "").orEmpty().split(' ').filter { it.isNotEmpty() },
            prefs.getInt("port", 8765),
            fingerprint,
            credential,
            prefs.getString("bluetooth", null),
        )
    }

    /** Returns false if the phone could not store it. Writes to the disk, so not for the main thread. */
    @SuppressLint("UseKtx") // The short form does not tell whether it worked.
    fun save(laptop: PairedLaptop): Boolean = prefs.edit()
        .putString("name", laptop.name)
        .putString("hosts", laptop.hosts.joinToString(" "))
        .putInt("port", laptop.port)
        .putString("fingerprint", Base64.encodeToString(laptop.fingerprint, Base64.NO_WRAP))
        .putString("credential", encrypt(laptop.credential))
        .putString("bluetooth", laptop.bluetoothAddress)
        .commit()

    /** Remembers where the paired laptop was found, so the next start is faster. */
    fun rememberAddress(host: String, port: Int) {
        val hosts = prefs.getString("hosts", "").orEmpty().split(' ').filter { it.isNotEmpty() && it != host }
        prefs.edit {
            putString("hosts", (listOf(host) + hosts).take(5).joinToString(" "))
            putInt("port", port)
        }
    }

    fun setBluetoothAddress(address: String) = prefs.edit { putString("bluetooth", address) }

    fun forget() = prefs.edit(commit = true) {
        for (key in listOf("name", "hosts", "port", "fingerprint", "credential", "bluetooth")) remove(key)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_NAME, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.encodeToByteArray()), Base64.NO_WRAP)
    }

    /** Returns null if the key is gone, for example after a restore. Then the phone must pair again. */
    private fun decrypt(text: String): String? = try {
        val data = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        cipher.doFinal(data, 12, data.size - 12).decodeToString()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val KEY_NAME = "pocketmic-credential"
        const val CIPHER = "AES/GCM/NoPadding"
    }
}
