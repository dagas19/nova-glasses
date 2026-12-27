package io.github.dagas19.glasses.net.engine.soniox

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.internal.ws.RealWebSocket
import okio.ByteString
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** The engine's side of the socket. It remembers all connections and says only what a test tells it to. */
class FakeSoniox : AutoCloseable {
    private val server = MockWebServer()
    val connections = CopyOnWriteArrayList<Connection>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val connection = Connection(request.headers["Authorization"], request.url.encodedQuery)
                connections += connection
                return MockResponse.Builder().webSocketUpgrade(connection).build()
            }
        }
        server.start()
    }

    fun url(query: String = "") = server.url("/transcribe-websocket$query").toString().replaceFirst("http", "ws")

    override fun close() = server.close()

    class Connection(val authorization: String?, val query: String?) : WebSocketListener() {
        val texts = CopyOnWriteArrayList<String>()

        /** The first sample of each piece of sound. */
        val sounds = CopyOnWriteArrayList<Int>()

        /** What came, in order: the text, or "sound". */
        val all = CopyOnWriteArrayList<String>()

        @Volatile
        var closeCode: Int? = null
            private set

        @Volatile
        private var socket: WebSocket? = null

        val pings get() = texts.filter { "\"ping\"" in it }

        fun say(text: String) = check(socket!!.send(text))

        /** As when the network goes away: no close frame. `cancel` works only on the client's side. */
        fun cut() = (socket as RealWebSocket).failWebSocket(IOException("cut"))

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            texts += text
            all += text
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            sounds += (bytes[0].toInt() and 0xff) or (bytes[1].toInt() shl 8)
            all += "sound"
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            closeCode = code
            webSocket.close(code, null)
        }
    }
}
