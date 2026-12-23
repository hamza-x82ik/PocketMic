package io.github.hamzax82ik.pocketmic

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.hamzax82ik.pocketmic.core.Fingerprint
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** The certificate of the simulated laptop. Android creates a self-signed one for each new Keystore key. */
internal object LaptopIdentity {
    val fingerprint: ByteArray
    val tls: SSLContext

    init {
        val alias = "pocketmic-test-laptop"
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                    .build(),
            )
        }.generateKeyPair()
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        fingerprint = Fingerprint.of(keys.getCertificate(alias).encoded)
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, null) }
        // Only this key is wanted, but the app's own AES key in the same store is ignored by TLS.
        tls = SSLContext.getInstance("TLS").apply { init(factory.keyManagers, null, null) }
    }
}
