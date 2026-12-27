package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.FrameKind
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.PairRequest
import io.github.dagas19.glasses.core.wire.Pong
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.core.wire.Welcome
import io.github.dagas19.glasses.core.wire.WireReader
import io.github.dagas19.glasses.core.wire.toJson
import io.github.dagas19.glasses.hub.LensLinks
import io.github.dagas19.glasses.hub.pairing.CERTIFICATE
import io.github.dagas19.glasses.hub.pairing.Pairing
import io.github.dagas19.glasses.hub.pairing.STORE_PASSWORD
import io.github.dagas19.glasses.net.line.LINE_PATH
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import io.github.dagas19.glasses.core.wire.Frame as WireFrame

const val LINE_PORT = 8481

private const val OLDEST = 1
private const val NEWEST = 1
private const val LEAVE_MS = 2_000L
private const val MOST_BYTES = 65_536L
private const val MOST_WAITING = 64

/** Time for the line. A test turns it by hand. */
class LineTime(
    val now: () -> Long = { System.nanoTime() / 1_000_000 },
    val wait: suspend (ms: Long) -> Unit = { delay(it) },
)

/** Opens the line for real glasses, on every address of this computer. [log] never gets a word that was said. */
fun startLine(
    links: LensLinks,
    pairing: Pairing,
    log: (String) -> Unit,
    port: Int = LINE_PORT,
    time: LineTime = LineTime(),
): EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> {
    val door = Door(links, pairing, log, time)
    // Ktor wipes the password it gets, so each call makes a new one.
    val password = { STORE_PASSWORD.toCharArray() }
    return embeddedServer(
        Netty,
        configure = { sslConnector(pairing.certificate, CERTIFICATE, password, password) { this.port = port } },
    ) {
        install(WebSockets) {
            maxFrameSize = MOST_BYTES
            channels { incoming = bounded(MOST_WAITING) }
        }
        routing {
            webSocket(LINE_PATH) {
                door.visit(this)
                // Without this Ktor waits for ever for the answer of a visitor that is silent.
                throw CancellationException("the visit is over")
            }
        }
    }.start()
}

/** Lets the right glasses in and reads what they say. */
private class Door(
    private val links: LensLinks,
    private val pairing: Pairing,
    private val log: (String) -> Unit,
    private val time: LineTime,
) {
    private val tries = WrongTries(time.now)
    private val strangers = Semaphore(MOST_STRANGERS)

    suspend fun visit(session: DefaultWebSocketServerSession) {
        if (!strangers.tryAcquire()) return session.close()
        val text = try {
            firstText(session)
        } finally {
            strangers.release()
        } ?: return goodbye(session)
        val hello = parse { WireReader.toHub(text) as? Hello }?.takeIf { it.v.size == 2 }
        val refusal = refusal(session.call.request.local.remoteAddress, hello)
        if (hello == null || refusal != null) {
            log("glasses refused: $refusal")
            session.send(Frame.Text(Bye(refusal ?: "wrong_key").toJson()))
            return goodbye(session)
        }
        val link = GlassesLink(hello.id, session, time)
        link.send(Welcome(minOf(hello.v[1], NEWEST), "hub", listOf("pcm16", "places", "text")))
        log("${link.id}: connected, app ${hello.app.asName()}")
        links.came(link)
        try {
            talk(session, link)
        } finally {
            links.gone(link)
            log("${link.id}: gone")
        }
    }

    /** Ends when the glasses leave, are silent for too long, or got a Bye. Nothing is read any more after that. */
    private suspend fun talk(session: WebSocketSession, link: GlassesLink) = coroutineScope {
        val reading = launch { while (true) read(link, next(session) ?: break) }
        val writing = launch { link.write() }
        val speaking = launch { link.speak() }
        val pinging = launch { link.ping() }
        select {
            reading.onJoin {}
            pinging.onJoin { log("${link.id}: silent for too long") }
            link.leaving.onAwait {
                withTimeoutOrNull(LEAVE_MS) {
                    writing.join()
                    reading.join()
                }
            }
        }
        withContext(NonCancellable) { listOf(reading, writing, speaking, pinging).forEach { it.cancelAndJoin() } }
    }

    private suspend fun firstText(session: WebSocketSession): String? = coroutineScope {
        val late = launch {
            time.wait(HELLO_MS)
            session.close()
            session.incoming.cancel()
        }
        val first = next(session) as? Frame.Text
        late.cancel()
        first?.readText()
    }

    private fun refusal(address: String, hello: Hello?): String? = when {
        hello != null && hello.v[1] < OLDEST -> "update_glasses"
        hello != null && hello.v[0] > NEWEST -> "update_hub"
        else -> tries.judge(address, hello != null && pairing.allows(hello.id, hello.key))
    }

    private suspend fun goodbye(session: WebSocketSession) {
        withTimeoutOrNull(LEAVE_MS) {
            session.close()
            do {
                val more = next(session)
            } while (more != null)
        }
    }

    private fun read(link: GlassesLink, frame: Frame) {
        link.heard()
        when (frame) {
            is Frame.Text -> parse(link) { WireReader.toHub(frame.readText()) }?.let { message(link, it) }
            is Frame.Binary -> parse(link) { WireFrame.read(frame.data) }?.let { sound(link, it) }
            else -> Unit
        }
    }

    private fun message(link: GlassesLink, m: ToHub) {
        when (m) {
            is State -> {
                link.display(m.display)
                log("${link.id}: display ${m.display}, battery ${m.battery} %, ${m.temp} C, charging ${m.charging}")
            }
            is Log -> log("${link.id}: ${m.what.asName()} at ${m.at} ${detailsOf(m)}")
            is Listen -> {
                link.listens(m.on && m.captions)
                links.message(link, m)
            }
            is Hello, is PairRequest, is Pong -> Unit
            else -> links.message(link, m)
        }
    }

    private fun sound(link: GlassesLink, frame: WireFrame) {
        if (frame.kind == FrameKind.SOUND_PCM) links.sound(link, frame.pcm(), frame.atMs)
    }

    private fun <T : Any> parse(link: GlassesLink, read: () -> T?): T? =
        parse({ log("${link.id}: a broken message was skipped") }, read)

    /** The error itself is never logged: it quotes the message. */
    private fun <T : Any> parse(broken: () -> Unit = {}, read: () -> T?): T? = try {
        read()
    } catch (_: IllegalArgumentException) {
        broken()
        null
    }

    companion object {
        const val HELLO_MS = 10_000L

        /** So many visitors may stand at the door before they said who they are. */
        const val MOST_STRANGERS = 20
        private const val MOST_LETTERS = 2_000
        private val NAME = Regex("[a-z0-9_.-]{1,24}")

        /** The texts that the glasses app writes itself: what it runs on, and why something failed. */
        private val OWN_TEXTS = setOf("app", "model", "system", "way", "refused", "failed", "limit", "text")

        /** What the system of the glasses says when they are put on or taken off. */
        private val WORN_TEXTS = setOf("name", "value", "type")

        /** Null when the connection is over, for whatever reason. */
        private suspend fun next(session: WebSocketSession): Frame? = session.incoming.receiveCatching().getOrNull()

        /** Free text could hold spoken words, so only names, numbers, [OWN_TEXTS] and [WORN_TEXTS] go to the log. */
        private fun String.asName() = takeIf(NAME::matches) ?: "?"

        private fun detailsOf(m: Log) = m.data.entries.mapNotNull { (name, value) ->
            val isText = name in OWN_TEXTS || m.what == "worn" && name in WORN_TEXTS
            val shown = if (isText) value.onOneRow() else numberOf(value) ?: numbersOf(value)
            shown?.let { "${name.asName()}=$it" }
        }.joinToString()

        private fun numbersOf(value: JsonElement): List<Int>? {
            val numbers = (value as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { one -> !one.isString }?.intOrNull }
            return numbers?.filterNotNull()?.takeIf { it.size == numbers.size }
        }

        /** Nothing in it can start a new row or steer the terminal. */
        private fun JsonElement.onOneRow() = toString().filter { it in ' '..'~' }.take(MOST_LETTERS)

        private fun numberOf(value: JsonElement): Any? {
            val plain = (value as? JsonPrimitive)?.takeIf { !it.isString }
            // The reader also lets words without quotes through.
            return plain?.doubleOrNull ?: plain?.booleanOrNull
        }
    }
}
