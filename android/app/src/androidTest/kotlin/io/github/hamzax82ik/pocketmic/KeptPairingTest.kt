package io.github.hamzax82ik.pocketmic

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Does an update from PocketMic to Duovaaz keep the paired laptop? The build job installs the last
 * version with the old name, runs [save], installs this version over it and runs [load].
 */
class KeptPairingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = PairingStore(context)
    private val appName get() = context.applicationInfo.loadLabel(context.packageManager).toString()

    @Test
    fun save() {
        assertEquals("This must run in the old version.", "PocketMic", appName)
        store.gainDb = 6f
        context.getSharedPreferences("test", Context.MODE_PRIVATE).edit().putString("id", store.deviceId).commit()
        // Last, because save waits for the disk. The two values above are written in the background,
        // and this process ends right after the test.
        assertTrue(store.save(PairedLaptop("Old laptop", listOf("192.0.2.10"), 8765, ByteArray(32) { 7 }, "secret", "001122334455")))
    }

    @Test
    fun load() {
        assertEquals("Duovaaz", appName)
        val laptop = store.load()
        assertNotNull("The paired laptop is forgotten.", laptop)
        assertEquals("Old laptop", laptop!!.name)
        assertEquals(listOf("192.0.2.10"), laptop.hosts)
        assertArrayEquals(ByteArray(32) { 7 }, laptop.fingerprint)
        assertEquals("secret", laptop.credential)       // decrypted with the key from the old version
        assertEquals("001122334455", laptop.bluetoothAddress)
        assertEquals(6f, store.gainDb)
        assertEquals(context.getSharedPreferences("test", Context.MODE_PRIVATE).getString("id", null), store.deviceId)
    }
}
