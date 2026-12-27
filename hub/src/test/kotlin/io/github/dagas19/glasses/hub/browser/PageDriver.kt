package io.github.dagas19.glasses.hub.browser

import io.github.dagas19.glasses.core.fake.FakeLens
import io.github.dagas19.glasses.core.fake.fixedWidths
import io.github.dagas19.glasses.core.lens.Lens
import io.github.dagas19.glasses.core.lens.LensEffect
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.hub.LensLinks
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets

const val PAGE_ID = "0a1b2c3d-0000"
val talk = Listen(true, listOf("tl", "en"), "en")

/** A [FakeLens] that answers each event as the test says. */
class AnsweringLens(val fake: FakeLens = FakeLens(), private val answers: (LensEvent) -> List<LensEffect>) : Lens by fake {
    override fun on(e: LensEvent): List<LensEffect> {
        fake.nextEffects = answers(e)
        return synchronized(fake.events) { fake.on(e) }
    }

    fun events(): List<LensEvent> = synchronized(fake.events) { fake.events.toList() }
}

fun settings(engineReady: Boolean = true) =
    BrowserSettings({ System.nanoTime() / 1_000_000 }, talk, fixedWidths) { engineReady }

/** Names the host it asks, as every browser does and the plain test client does not. */
fun ApplicationTestBuilder.browser() = createClient {
    install(ClientWebSockets)
    defaultRequest { header("Host", "127.0.0.1:8480") }
}

/** Opens the page's line like the page does. */
fun withPage(lens: Lens, links: LensLinks, engineReady: Boolean = true, test: suspend PageDriver.() -> Unit) =
    testApplication {
        application {
            install(WebSockets)
            routing { browserLens(links, settings(engineReady)) { lens } }
        }
        browser().webSocket("/lens") {
            val page = PageDriver(this)
            page.say("""{"t":"start","id":"$PAGE_ID","saved":{"size":"28"}}""")
            page.test()
        }
    }

class PageDriver(private val line: DefaultClientWebSocketSession) {
    suspend fun say(json: String) = line.send(Frame.Text(json))

    suspend fun sound(bytes: ByteArray) = line.send(Frame.Binary(true, bytes))

    /** The next message of this type. Others before it are skipped. */
    suspend fun next(type: String): JsonObject = withTimeout(5_000) {
        while (true) {
            val message = Json.parseToJsonElement((line.incoming.receive() as Frame.Text).readText()).jsonObject
            if (message.getValue("t").jsonPrimitive.content == type) return@withTimeout message
        }
        error("not reached")
    }

    suspend fun closed(): Short? = withTimeout(5_000) { line.closeReason.await()?.code }
}

suspend fun until(met: () -> Boolean) = withTimeout(5_000) { while (!met()) delay(5) }
