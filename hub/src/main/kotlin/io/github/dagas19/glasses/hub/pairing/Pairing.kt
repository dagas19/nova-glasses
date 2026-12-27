package io.github.dagas19.glasses.hub.pairing

import io.github.dagas19.glasses.net.line.fingerprint
import io.ktor.network.tls.certificates.buildKeyStore
import io.ktor.network.tls.extensions.HashAlgorithm
import java.io.File
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Properties
import javax.security.auth.x500.X500Principal

const val CERTIFICATE = "hub"

/** Ktor and Java want a password. It protects nothing: that only this user can read the folder does. */
const val STORE_PASSWORD = "not-a-secret"

private const val GLASSES_ID = "g1"

/** What the hub knows about the glasses it is linked to: never their key, only its hash. */
class Pairing(val certificate: KeyStore, private val keyHashes: Map<String, String>) {

    fun allows(id: String, key: String): Boolean {
        val stored = keyHashes[id].orEmpty()
        return MessageDigest.isEqual(hashOf(key).encodeToByteArray(), stored.encodeToByteArray())
    }
}

/**
 * On the first start it makes the certificate and one pair key, and writes `pairing.properties` into [root].
 * The build of the glasses app takes it from there. Later starts only bring its addresses up to date.
 * To pair again, delete the folder `.secrets/hub`.
 */
fun openPairing(root: File, port: Int, addresses: List<String> = ownAddresses()): Pairing {
    val folder = File(root, ".secrets/hub").apply { mkdirs() }
    Files.getFileAttributeView(folder.toPath(), PosixFileAttributeView::class.java)
        ?.setPermissions(PosixFilePermissions.fromString("rwx------"))
    val certificateFile = File(folder, "hub.p12")
    val hashFile = File(folder, "glasses.properties")
    val forTheBuild = File(root, "pairing.properties")

    val isNew = !certificateFile.exists() || !hashFile.exists()
    val certificate = if (isNew) newCertificate() else load(certificateFile)
    val key = if (isNew) newKey() else read(forTheBuild)["key"]
    val hashes = if (isNew) mapOf(GLASSES_ID to hashOf(key.orEmpty())) else read(hashFile)
    val pairing = Pairing(certificate, hashes)

    if (isNew) writeForMe(folder, certificateFile) { certificate.store(it, STORE_PASSWORD.toCharArray()) }
    if (key != null && pairing.allows(GLASSES_ID, key)) {
        val content = mapOf(
            "addresses" to addresses.joinToString(","),
            "port" to port.toString(),
            "hubKeySha256" to fingerprint(certificate.getCertificate(CERTIFICATE).publicKey),
            "id" to GLASSES_ID,
            "key" to key,
        )
        writeForMe(folder, forTheBuild) { content.toProperties().store(it, null) }
    }
    // Last, because it says that the first start is complete.
    if (isNew) writeForMe(folder, hashFile) { hashes.toProperties().store(it, null) }
    return pairing
}

/** The folder of this project, from any folder inside it. */
fun projectFolder(): File =
    generateSequence(File("").absoluteFile) { it.parentFile }.find { File(it, "settings.gradle.kts").exists() }
        ?: error("Start the hub inside the project folder.")

private fun newCertificate(): KeyStore = buildKeyStore {
    certificate(CERTIFICATE) {
        password = STORE_PASSWORD
        subject = X500Principal("CN=hub")
        hash = HashAlgorithm.SHA256
        keySizeInBits = 3_072
        daysValid = 3_653
    }
}

private fun newKey(): String = ByteArray(32).also(SecureRandom()::nextBytes).toHexString()

private fun hashOf(key: String): String =
    MessageDigest.getInstance("SHA-256").digest(key.encodeToByteArray()).toHexString()

private fun load(file: File): KeyStore = KeyStore.getInstance(file, STORE_PASSWORD.toCharArray())

private fun read(file: File): Map<String, String> {
    val content = Properties()
    if (file.exists()) file.inputStream().use(content::load)
    return content.stringPropertyNames().associateWith(content::getProperty)
}

/** A new temporary file can be read by its owner only, and it keeps that when it moves. */
private fun writeForMe(folder: File, file: File, write: (OutputStream) -> Unit) {
    val draft = Files.createTempFile(folder.toPath(), "new", null)
    Files.newOutputStream(draft).use(write)
    Files.move(draft, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}

private fun ownAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().asSequence()
    .filter { it.isUp && !it.isLoopback }
    .flatMap { it.inetAddresses.asSequence() }
    .filter { it is Inet4Address && !it.isLinkLocalAddress }
    .map { it.hostAddress }
    .toList()
