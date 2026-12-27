package io.github.dagas19.glasses.net.line

import java.security.MessageDigest
import java.security.PublicKey
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager

const val LINE_PATH = "/line"

/** Where the hub may be, and the [fingerprint] of its public key: the only thing that proves it is the hub. */
class PairedHub(val addresses: List<String>, val port: Int, val hubKeySha256: String) {
    init {
        require(addresses.isNotEmpty()) { "a hub without an address" }
    }
}

/** SHA-256 of the whole public key, in small hex letters. */
fun fingerprint(key: PublicKey): String =
    MessageDigest.getInstance("SHA-256").digest(key.encoded).toHexString()

/**
 * Trusts one public key and nothing else: no authority, no name, no date.
 * Only the first certificate counts. Its owner proves in the handshake that he has the private key;
 * the others are just data that anybody can send along.
 */
internal class OnlyThisHub(private val fingerprint: String) : X509TrustManager, HostnameVerifier {

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        if (!isHub(chain.firstOrNull())) throw CertificateException("this is not the paired hub")
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
        throw CertificateException("the line has no client certificates")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    /** The name does not matter, addresses change. The key is checked again on every connection. */
    override fun verify(hostname: String, session: SSLSession) = isHub(session.peerCertificates.firstOrNull())

    private fun isHub(first: Certificate?) = first != null && fingerprint(first.publicKey) == fingerprint
}
