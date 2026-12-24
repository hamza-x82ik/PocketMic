import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.apksig.apk.ApkUtils
import com.android.apksig.internal.apk.AndroidBinXmlParser
import com.android.apksig.util.DataSources
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import kotlin.system.exitProcess

/*
 * Signs the phone app with the owner's permanent key, on the owner's computer. GitHub builds the
 * app without a signature, so the key never has to leave that computer.
 *
 *   apk-sign sign <unsigned.apk> <new signed.apk> <key file>
 *   apk-sign check <signed.apk>
 *
 * It uses Google's own signing library and does not need the Android SDK.
 */
fun main(args: Array<String>) {
    try {
        when {
            args.size == 4 && args[0] == "sign" -> sign(File(args[1]), File(args[2]), File(args[3]))
            args.size == 2 && args[0] == "check" -> check(File(args[1]))
            else -> stop("Usage: apk-sign sign <unsigned.apk> <new signed.apk> <key file>\n       apk-sign check <signed.apk>")
        }
    } catch (e: GeneralSecurityException) {
        stop("The key could not be used: ${e.message}")
    } catch (e: java.io.IOException) {
        stop(e.message ?: "A file could not be read or written.")
    }
}

private fun sign(unsigned: File, signed: File, keyFile: File) {
    refuseTestBuild(unsigned)
    if (signed.exists()) stop("$signed already exists. Nothing was changed.")
    val password = askPassword()
    val keys = KeyStore.getInstance(keyFile, password)
    val name = keys.aliases().toList().singleOrNull { keys.isKeyEntry(it) } ?: stop("The key file must contain exactly one key.")
    val key = keys.getKey(name, password) as PrivateKey
    password.fill(' ')
    val certificates = keys.getCertificateChain(name).map { it as X509Certificate }
    ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder(name, key, certificates).build()))
        .setInputApk(unsigned)
        .setOutputApk(signed)
        .build()
        .sign()
    check(signed)
}

private fun check(apk: File) {
    refuseTestBuild(apk)
    val result = ApkVerifier.Builder(apk).build().verify()
    if (!result.isVerified) stop("The signature is NOT valid: ${result.errors.joinToString()}")
    println("Valid signature: $apk")
    println("Key fingerprint (SHA-256): ${sha256(result.signerCertificates.single().encoded)}")
    println("File checksum   (SHA-256): ${sha256(apk.readBytes())}")
    val manifest = RandomAccessFile(apk, "r").use { ApkUtils.getAndroidManifest(DataSources.asDataSource(it)) }
    println("App: ${ApkUtils.getPackageNameFromBinaryAndroidManifest(manifest.duplicate().order(manifest.order()))}")
    println("Version: ${versionName(manifest)} (${ApkUtils.getVersionCodeFromBinaryAndroidManifest(manifest.duplicate().order(manifest.order()))})")
}

/** The library has a function for the version code, but none for the name that people see. */
private fun versionName(manifest: ByteBuffer): String {
    val parser = AndroidBinXmlParser(manifest.duplicate().order(manifest.order()))
    while (parser.next() != AndroidBinXmlParser.EVENT_END_DOCUMENT) {
        if (parser.eventType != AndroidBinXmlParser.EVENT_START_ELEMENT) continue
        for (i in 0 until parser.attributeCount) if (parser.getAttributeNameResourceId(i) == VERSION_NAME) return parser.getAttributeStringValue(i)
    }
    return "unknown"
}

private const val VERSION_NAME = 0x0101021c      // android.R.attr.versionName

/** A debug build can be examined by any program on a connected PC. It must never be published. */
private fun refuseTestBuild(apk: File) = RandomAccessFile(apk, "r").use {
    val manifest = ApkUtils.getAndroidManifest(DataSources.asDataSource(it))
    if (ApkUtils.getDebuggableFromBinaryAndroidManifest(manifest)) stop("$apk is a debug build. Debug builds are only for private tests.")
}

/** Never as an argument, because other programs can read those. Without a console it comes from a pipe. */
private fun askPassword(): CharArray =
    System.console()?.readPassword("Password of the key (nothing appears while you type): ")
        ?: readlnOrNull()?.toCharArray()
        ?: stop("No password.")

private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun stop(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
