package io.github.dagas19.glasses.hub.pairing

import io.github.dagas19.glasses.net.line.fingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.util.Properties

class PairingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val root get() = folder.root
    private val written get() = Properties().apply { File(root, "pairing.properties").inputStream().use(::load) }

    private fun rights(path: String) =
        PosixFilePermissions.toString(Files.getPosixFilePermissions(File(root, path).toPath()))

    private fun open(vararg addresses: String = arrayOf("192.0.2.1", "192.0.2.2")) =
        openPairing(root, 8481, addresses.toList())

    @Test
    fun `the first start writes what the glasses need`() {
        val pairing = open()
        val certificate = pairing.certificate.getCertificate(CERTIFICATE)
        assertEquals("192.0.2.1,192.0.2.2", written["addresses"])
        assertEquals("8481", written["port"])
        assertEquals(fingerprint(certificate.publicKey), written["hubKeySha256"])
        assertEquals(setOf("addresses", "port", "hubKeySha256", "id", "key"), written.stringPropertyNames())
        assertTrue(pairing.allows(written.getProperty("id"), written.getProperty("key")))
        assertEquals("256 bit", 64, written.getProperty("key").length)
    }

    @Test
    fun `only this id with this key is allowed`() {
        val pairing = open()
        val key = written.getProperty("key")
        assertFalse(pairing.allows("g1", key.dropLast(1)))
        assertFalse(pairing.allows("g1", ""))
        assertFalse(pairing.allows("g2", key))
        assertFalse(pairing.allows("g2", ""))
    }

    @Test
    fun `the certificate is strong and lasts 10 years`() {
        val certificate = open().certificate.getCertificate(CERTIFICATE) as X509Certificate
        assertEquals("SHA256withRSA", certificate.sigAlgName)
        assertEquals(3_072, (certificate.publicKey as RSAPublicKey).modulus.bitLength())
        val lasts = Duration.between(certificate.notBefore.toInstant(), certificate.notAfter.toInstant())
        assertTrue(lasts.toDays() >= 3_652)
    }

    @Test
    fun `S1 only this user can read the files, and the hub's own folder holds no key`() {
        open()
        val key = written.getProperty("key")
        assertEquals("rwx------", rights(".secrets/hub"))
        assertEquals("rw-------", rights("pairing.properties"))
        val inside = File(root, ".secrets/hub").listFiles().orEmpty()
        assertEquals(setOf("hub.p12", "glasses.properties"), inside.map { it.name }.toSet())
        inside.forEach {
            assertEquals("rw-------", rights(".secrets/hub/${it.name}"))
            assertFalse(it.name, it.readBytes().decodeToString().contains(key))
        }
    }

    @Test
    fun `the next start keeps the keys and brings the addresses up to date`() {
        open()
        val before = written
        val pairing = open("192.0.2.9")
        assertEquals("192.0.2.9", written["addresses"])
        assertEquals(before["key"], written["key"])
        assertEquals(before["hubKeySha256"], written["hubKeySha256"])
        assertTrue(pairing.allows("g1", before.getProperty("key")))
    }

    @Test
    fun `without the file for the build the glasses still get in`() {
        open()
        val key = written.getProperty("key")
        Files.delete(File(root, "pairing.properties").toPath())
        assertTrue(open().allows("g1", key))
        assertFalse(File(root, "pairing.properties").exists())
    }

    @Test
    fun `a first start that did not end is done again`() {
        open()
        val key = written.getProperty("key")
        Files.delete(File(root, ".secrets/hub/glasses.properties").toPath())
        val pairing = open()
        assertNotEquals(key, written.getProperty("key"))
        assertTrue(pairing.allows("g1", written.getProperty("key")))
        assertFalse(pairing.allows("g1", key))
    }

    @Test
    fun `git leaves the files alone`() {
        val ignored = File(projectFolder(), ".gitignore").readLines()
        assertTrue(ignored.containsAll(listOf("*.properties", ".secrets/")))
    }
}
