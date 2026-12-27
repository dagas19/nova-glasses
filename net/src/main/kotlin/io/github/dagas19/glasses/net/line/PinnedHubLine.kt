package io.github.dagas19.glasses.net.line

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.HubLine
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.FrameKind
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Ping
import io.github.dagas19.glasses.core.wire.Pong
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.core.wire.Welcome
import io.github.dagas19.glasses.core.wire.WireReader
import io.github.dagas19.glasses.core.wire.toJson
import io.github.dagas19.glasses.net.engine.ThreadWorker
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext

/**
 * The line to the one paired hub, over any of its addresses. It starts to connect when it is made.
 *
 * [now] = the glasses' clock. [after] runs work once after some milliseconds, on any thread; null = by itself.
 * [out] is called on the thread of this line, one event after the other.
 */
class PinnedHubLine(
    private val hub: PairedHub,
    private val hello: Hello,
    private val now: () -> Long,
    after: ((ms: Long, work: () -> Unit) -> Unit)? = null,
    private val out: (HubEvent) -> Unit,
) : HubLine {
    /** All that follows is only touched on this one thread. */
    private val worker = ThreadWorker("hub-line")
    private val after: (Long, () -> Unit) -> Unit = after ?: { ms, work -> worker.after(ms, work) }
    private val client = clientFor(hub)
    private val waiting = Waiting { from, to -> tell(HubEvent.SoundLost(from, to)) }
    private val frames = AtomicInteger()

    @Volatile
    private var closed = false

    private var round: Round? = null
    private var link: Link? = null
    private var step = 0
    private var retry = 0
    private var watch = 0
    private var feeding = false
    private var display = true
    private var listening = false

    /** One try on all addresses, and the connection that came out of it. */
    private class Round {
        val sockets = mutableListOf<WebSocket>()
        var winner: WebSocket? = null
        var welcomeAt: Long? = null
        var heardAt = 0L
    }

    init {
        worker.run {
            change(Link.SEARCHING)
            connect()
        }
    }

    override fun send(m: ToHub) = worker.run {
        val before = patienceMs()
        if (m is State) display = m.display
        if (m is Listen) listening = m.on && m.captions
        // The hub changes the time between its pings now and sends one at once.
        if (patienceMs() != before) {
            round?.let {
                it.heardAt = now()
                if (it.winner != null) watch(it)
            }
        }
        waiting.add(m)
        feed()
    }

    override fun sound(pcm: ShortArray, atMs: Long) {
        val frame = Frame.sound(frames.getAndIncrement(), atMs, pcm)
        worker.run {
            waiting.add(frame)
            feed()
        }
    }

    override fun retryNow() = worker.run {
        if (round == null) connect()
    }

    override fun close() {
        closed = true
        worker.run {
            val winner = round?.winner
            winner?.close(NORMAL, null)
            round?.sockets?.forEach { if (it !== winner) it.cancel() }
            client.dispatcher.executorService.shutdown()
            worker.close()
        }
    }

    private fun tell(event: HubEvent) {
        if (!closed) out(event)
    }

    private fun connect() {
        retry++
        step = 1
        openAll()
    }

    private fun openAll() {
        val round = Round().also { this.round = it }
        hub.addresses.forEach { address ->
            val url = HttpUrl.Builder().scheme("https").host(address).port(hub.port).encodedPath(LINE_PATH).build()
            round.sockets += client.newWebSocket(Request(url), Ears(round))
        }
    }

    private fun opened(round: Round, socket: WebSocket) {
        if (round !== this.round || round.winner != null) return socket.cancel()
        round.winner = socket
        round.sockets.forEach { if (it !== socket) it.cancel() }
        socket.send(hello.toJson())
        round.heardAt = now()
        watch(round)
    }

    private fun ended(round: Round, socket: WebSocket) {
        if (round !== this.round) return
        round.sockets -= socket
        val all = round.winner == null && round.sockets.isEmpty()
        if (all || socket === round.winner) lost()
    }

    private fun lost() {
        val welcomeAt = round?.welcomeAt
        if (welcomeAt != null && now() - welcomeAt >= STEADY_MS) step = 0
        leave()
        val turn = ++retry
        val wait = RETRY_MS[step]
        step = minOf(step + 1, RETRY_MS.lastIndex)
        if (wait == 0L) return openAll()
        after(wait) { worker.run { if (turn == retry) openAll() } }
    }

    private fun leave() {
        round?.sockets?.forEach { it.cancel() }
        round = null
        waiting.disconnected()
        if (link == Link.CONNECTED) change(Link.SEARCHING)
    }

    private fun heard(round: Round, text: String) {
        if (round !== this.round) return
        round.heardAt = now()
        val message = try {
            WireReader.toGlasses(text)
        } catch (_: IllegalArgumentException) {
            null
        }
        when (message) {
            null -> return
            is Ping -> return send(Pong(now(), message.ping))
            is Welcome -> {
                round.welcomeAt = now()
                change(Link.CONNECTED)
                waiting.connected()
            }
            else -> Unit
        }
        tell(HubEvent.Message(message))
        if (message is Bye) refused(message) else feed()
    }

    private fun heard(round: Round, bytes: ByteString) {
        if (round !== this.round) return
        round.heardAt = now()
        val frame = try {
            Frame.read(bytes.toByteArray())
        } catch (_: IllegalArgumentException) {
            null
        }
        if (frame?.kind == FrameKind.SOUND_PCM) tell(HubEvent.Sound(frame.number, frame.pcm()))
    }

    /** The hub does not want us now. Asking again soon would change nothing. */
    private fun refused(bye: Bye) {
        round?.welcomeAt = null
        step = RETRY_MS.lastIndex
        if (bye.why == "wrong_key") change(Link.NOT_PAIRED)
        lost()
    }

    private fun change(to: Link) {
        if (link == to) return
        link = to
        tell(HubEvent.LinkChanged(to))
    }

    /** OkHttp does not say when its queue is empty again, so while something waits we look again. */
    private fun feed() {
        val socket = round?.takeIf { it.welcomeAt != null }?.winner ?: return
        while (socket.queueSize() < FULL_BYTES) {
            when (val item = waiting.next() ?: return) {
                is Waiting.Text -> socket.send(item.message.toJson())
                is Waiting.Sound -> socket.send(item.frame.toBytes().toByteString())
            }
        }
        if (feeding || waiting.isEmpty()) return
        feeding = true
        after(FEED_MS) {
            worker.run {
                feeding = false
                feed()
            }
        }
    }

    /** The hub pings, so silence means that the connection is dead. One timer, not one for each message. */
    private fun watch(round: Round) {
        val turn = ++watch
        val left = round.heardAt + patienceMs() - now()
        if (left <= 0) return lost()
        after(left) { worker.run { if (turn == watch && round === this.round) watch(round) } }
    }

    private fun patienceMs() = if (listening) SILENT_IN_TALK_MS else if (display) SILENT_MS else SILENT_AT_REST_MS

    private inner class Ears(private val round: Round) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = worker.run { opened(round, webSocket) }

        override fun onMessage(webSocket: WebSocket, text: String) = worker.run { heard(round, text) }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = worker.run { heard(round, bytes) }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL, null)
            worker.run { ended(round, webSocket) }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            worker.run { ended(round, webSocket) }
    }

    companion object {
        val RETRY_MS = listOf(0L, 500, 1_000, 2_000, 5_000, 10_000, 30_000, 60_000)

        /** A connection that held this long was a good one: the next try starts at once. */
        const val STEADY_MS = 10_000L

        /** Two pings of the hub are missing: it pings every 5 s in a talk, every 15 s, with the display off every 60 s. */
        const val SILENT_IN_TALK_MS = 12_000L
        const val SILENT_MS = 40_000L
        const val SILENT_AT_REST_MS = 130_000L

        const val FULL_BYTES = 8_192L
        const val FEED_MS = 50L
        private const val TRY_S = 5L
        private const val NORMAL = 1000

        private fun clientFor(hub: PairedHub): OkHttpClient {
            val trust = OnlyThisHub(hub.hubKeySha256)
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            return OkHttpClient.Builder()
                .sslSocketFactory(tls.socketFactory, trust)
                .hostnameVerifier(trust)
                .proxy(Proxy.NO_PROXY)
                .retryOnConnectionFailure(false)
                .connectTimeout(TRY_S, TimeUnit.SECONDS)
                .readTimeout(TRY_S, TimeUnit.SECONDS)
                .build()
        }
    }
}
