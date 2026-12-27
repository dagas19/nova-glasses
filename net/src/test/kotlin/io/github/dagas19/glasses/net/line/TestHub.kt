package io.github.dagas19.glasses.net.line

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

private const val PASSWORD = "test-only"

/** Makes a certificate with Java's own tool, because there is no open call for it. */
fun newIdentity(folder: File, name: String): KeyStore {
    val file = File(folder, "$name.jks")
    val tool = File(System.getProperty("java.home"), "bin/keytool").path
    val made = ProcessBuilder(
        tool, "-genkeypair", "-alias", "hub", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=$name",
        "-storetype", "JKS", "-keystore", file.path, "-storepass", PASSWORD, "-keypass", PASSWORD,
    ).redirectErrorStream(true).start()
    val said = made.inputStream.bufferedReader().readText()
    check(made.waitFor() == 0) { said }
    return KeyStore.getInstance(file, PASSWORD.toCharArray())
}

fun KeyStore.fingerprint(): String = fingerprint(getCertificate("hub").publicKey)

/** The own key of [this], but the certificate of [other] is sent along. */
fun KeyStore.withCertificateOf(other: KeyStore): KeyStore = KeyStore.getInstance("JKS").also {
    it.load(null, null)
    val chain = arrayOf(getCertificate("hub"), other.getCertificate("hub"))
    it.setKeyEntry("hub", getKey("hub", PASSWORD.toCharArray()), PASSWORD.toCharArray(), chain)
}

/** A hub that a test plays by hand. It says [greeting] to each hello. */
class TestHub(
    identity: KeyStore,
    address: String = "127.0.0.1",
    port: Int = 0,
    private val greeting: String? = """{"t":"welcome","v":1,"hub":"test","can":[]}""",
) : AutoCloseable {
    /** Free this to let the hub read on. */
    @Volatile
    var hold: CountDownLatch? = null
    val texts = LinkedBlockingQueue<String>()
    val sounds = LinkedBlockingQueue<ByteString>()
    val sockets = LinkedBlockingQueue<WebSocket>()
    private val server = MockWebServer()
    val port get() = server.port
    val requests get() = server.requestCount

    init {
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(identity, PASSWORD.toCharArray())
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        server.useHttps(tls.socketFactory)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                MockResponse.Builder().webSocketUpgrade(Listener()).build()
        }
        server.start(InetAddress.getByName(address), port)
    }

    fun nextText(): String = checkNotNull(texts.poll(5, TimeUnit.SECONDS)) { "the hub heard nothing" }

    fun nextSocket(): WebSocket = checkNotNull(sockets.poll(5, TimeUnit.SECONDS)) { "nobody came" }

    override fun close() {
        hold?.countDown()
        server.close()
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            sockets += webSocket
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            texts += text
            if ("\"hello\"" in text && greeting != null) webSocket.send(greeting)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            hold?.await()
            sounds += bytes
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }
    }
}
