package io.github.hamzax82ik.pocketmic.core

import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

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
