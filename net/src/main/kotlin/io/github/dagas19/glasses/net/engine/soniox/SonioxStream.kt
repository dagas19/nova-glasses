package io.github.dagas19.glasses.net.engine.soniox

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineStream
import io.github.dagas19.glasses.net.engine.EngineTrouble
import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One stream over as many connections as it takes. The steps are the client checklist of
 * https://docs.soniox.com/stt/rt/stream-reconnect. Everything below the public calls runs on [worker].
 */
internal class SonioxStream(
    private val client: OkHttpClient,
    private val request: (url: String) -> Request,
    private val startMessage: String,
    private val worker: Worker,
    private val out: (EngineEvent) -> Unit,
) : EngineStream {
    private class Message(val number: Long, val sendTo: (WebSocket) -> Unit)

    private val times = TimeTable()

    /** What the engine may not have yet. Numbers start at 1 and go on over all connections. */
    private val unconfirmed = ArrayDeque<Message>()
    private var sent = 0L
    private var lastSeq = 0L

    /** The connection in use. News from any other one is old and gets skipped. */
    private var socket: WebSocket? = null

    /** False from the loss of a connection until the engine has taken up the stream on a new one. */
    private var connected = false
    private var started = false
    private var closing = false
    private var over = false
    private var guesses = false

    private var again: Request? = null
    private var token = ""

    private var pingId = 0L
    private var sentBeforePing = 0L
    private var pongMissing = false

    /** The next ping, or the end of one try to reconnect, or the pause before the next try. */
    private var nextStep: Waiting? = null

    /** When to give up. */
    private var limit: Waiting? = null

    override fun sound(pcm: ShortArray, atMs: Long) {
        val bytes = bytes(pcm)
        worker.run {
            if (over || closing) return@run
            times.sound(pcm.size, atMs)
            send { it.send(bytes) }
        }
    }

    override fun finishNow() = worker.run { control("finalize") }

    override fun keepAlive() = worker.run { control("keepalive") }

    /** The last words still come, then the stream ends. */
    override fun close() = worker.run {
        when {
            over || closing -> Unit
            connected -> {
                closing = true
                send { it.send("") }
                giveUpAfter(LAST_WORDS_MS)
            }
            else -> end()
        }
    }

    fun start(url: String) {
        connect(request(url), startMessage)
        connected = true
        giveUpAfter(START_MS)
    }

    private fun control(type: String) {
        if (over || closing) return
        val text = buildJsonObject { put("type", type) }.toString()
        send { it.send(text) }
    }

    private fun send(sendTo: (WebSocket) -> Unit) {
        val message = Message(++sent, sendTo)
        unconfirmed += message
        if (connected) socket?.let(message.sendTo)
    }

    /** OkHttp keeps [first] and all that follows until the connection is open. */
    private fun connect(request: Request, first: String) {
        socket = client.newWebSocket(request, Ear()).also { it.send(first) }
    }

    private inner class Ear : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) = ifInUse(webSocket) { read(text) }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = ifInUse(webSocket) { lost() }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = ifInUse(webSocket) { lost() }

        private fun ifInUse(webSocket: WebSocket, work: () -> Unit) = worker.run { if (webSocket === socket) work() }
    }

    private fun read(text: String) {
        val answer = SonioxAnswer.read(text) ?: return fail(EngineEvent.Failed(EngineTrouble.DOWN, retry = true))
        when {
            answer.errorCode != null -> fail(answer.failure(answer.errorCode))
            answer.type == "pong" -> pong(answer.id)
            answer.type == "reconnected" -> takenUp(answer)
            else -> {
                if (answer.reconnectToken != null && answer.reconnectUrl != null) {
                    token = answer.reconnectToken
                    again = request(answer.reconnectUrl)
                }
                if (!started) {
                    started = true
                    ping()
                    stillThere()
                }
                words(answer)
            }
        }
    }

    private fun words(answer: SonioxAnswer) {
        answer.seq?.let { lastSeq = it }
        val (final, guessed) = answer.tokens.filterNot { it.isMarker }.map { it.toWord(times) }.partition { it.final }
        if (final.isNotEmpty() || guessed.isNotEmpty() || guesses) out(EngineEvent.Words(final + guessed))
        guesses = guessed.isNotEmpty()
        if (answer.tokens.any { it.text == SonioxAnswer.FINALIZED }) out(EngineEvent.Finished)
        if (answer.finished) end()
    }

    private fun ping() {
        if (pongMissing) return lost()
        pongMissing = true
        sentBeforePing = sent
        val text = buildJsonObject {
            put("type", "ping")
            put("id", ++pingId)
        }.toString()
        socket?.send(text)
        nextStep = worker.after(PING_MS, ::ping)
    }

    private fun pong(id: Long?) {
        if (id != pingId) return
        pongMissing = false
        confirmed(sentBeforePing)
        stillThere()
    }

    private fun confirmed(number: Long) {
        while (unconfirmed.isNotEmpty() && unconfirmed.first().number <= number) unconfirmed.removeFirst()
    }

    /** `cancel`, never `close`: a normal close that still gets through would end the stream. */
    private fun lost() {
        val firstTry = connected
        socket?.cancel()
        socket = null
        connected = false
        nextStep?.cancel()
        val again = again
        when {
            closing -> end()
            again == null -> fail(EngineEvent.Failed(EngineTrouble.OFFLINE, retry = true))
            firstTry -> reconnect(again)
            else -> nextStep = worker.after(PAUSE_MS) { reconnect(again) }
        }
    }

    private fun reconnect(again: Request) {
        val hello = buildJsonObject {
            put("type", "reconnect")
            put("reconnect_token", token)
            put("last_seq", lastSeq)
        }.toString()
        connect(again, hello)
        nextStep = worker.after(PING_MS, ::lost)
    }

    private fun takenUp(answer: SonioxAnswer) {
        val connection = socket ?: return
        token = answer.reconnectToken ?: token
        nextStep?.cancel()
        confirmed(answer.lastRequest ?: 0)
        unconfirmed.forEach { it.sendTo(connection) }
        connected = true
        pongMissing = false
        ping()
        stillThere()
    }

    /** The engine waits this long for us, counted from the last message it got. */
    private fun stillThere() {
        if (!closing) giveUpAfter(WINDOW_MS)
    }

    private fun giveUpAfter(ms: Long) {
        limit?.cancel()
        limit = worker.after(ms) { fail(EngineEvent.Failed(EngineTrouble.OFFLINE, retry = true)) }
    }

    private fun fail(why: EngineEvent.Failed) {
        val wanted = !closing
        socket?.cancel()
        socket = null
        end()
        if (wanted) out(why)
    }

    private fun end() {
        over = true
        socket?.close(NORMAL_END, null)
        socket = null
        nextStep?.cancel()
        limit?.cancel()
        unconfirmed.clear()
    }

    private companion object {
        const val NORMAL_END = 1000

        /** The engine drops a stream that is silent this long, its `idle_timeout_ms`. */
        const val WINDOW_MS = 20_000L
        const val PING_MS = WINDOW_MS / 4
        const val PAUSE_MS = 500L
        const val START_MS = 10_000L
        const val LAST_WORDS_MS = 3_000L

        fun bytes(pcm: ShortArray): ByteString {
            val buffer = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            buffer.asShortBuffer().put(pcm)
            return buffer.array().toByteString()
        }
    }
}
