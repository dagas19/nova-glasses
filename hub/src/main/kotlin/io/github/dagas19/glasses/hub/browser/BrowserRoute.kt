package io.github.dagas19.glasses.hub.browser

import io.github.dagas19.glasses.core.lens.FontWidths
import io.github.dagas19.glasses.core.lens.Lens
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.hub.LensLinks
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.http.content.staticResources
import io.ktor.server.response.header
import io.ktor.server.routing.Route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import io.ktor.websocket.Frame as SocketFrame

/**
 * [clock] = milliseconds that never go back. [talk] = what a talk asks for when a button of the page starts it;
 * its `mic` is filled in here. [engineReady] = there is an engine key, so the microphone can be used.
 */
class BrowserSettings(
    val clock: () -> Long,
    val talk: Listen,
    val widths: FontWidths = AwtWidths,
    val engineReady: () -> Boolean,
)

private const val NO_ENGINE = "Live captions need a Soniox key. This computer has none yet."
private val pageId = Regex("[0-9a-f-]{8,40}")

/** The page at `/` and its line at `/lens`. The application needs the WebSockets plugin. */
fun Route.browserLens(links: LensLinks, settings: BrowserSettings, newLens: (FontWidths) -> Lens) = onThisComputer {
    install(OwnPartsOnly)
    staticResources("/", "web")
    staticResources("/font", "font")
    webSocket("/lens") {
        try {
            serve(links, settings, newLens(settings.widths))
        } catch (e: IllegalArgumentException) {
            close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "The page sent something broken."))
        }
    }
}

/** No other page may put this one in a frame and trick somebody into the microphone button. */
private val OwnPartsOnly = createRouteScopedPlugin("OwnPartsOnly") {
    onCall { it.response.header("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'") }
}

private suspend fun DefaultWebSocketServerSession.serve(links: LensLinks, settings: BrowserSettings, lens: Lens) {
    val first = incoming.receiveCatching().getOrNull() ?: return
    val start = (first as? SocketFrame.Text)?.let { readFromPage(it.readText()) } as? FromPage.Start
    require(start != null && pageId.matches(start.id)) { "a page starts with its id" }

    val missing = if (settings.engineReady()) null else NO_ENGINE
    val browser = BrowserLens("browser-${start.id}", lens, links, settings, missing) {
        send(SocketFrame.Text(it.toJson()))
    }
    val work = launch {
        browser.run(start.saved)
        close(CloseReason(CloseReason.Codes.NORMAL, "Open in a newer page."))
    }
    try {
        for (frame in incoming) when (frame) {
            is SocketFrame.Text -> browser.fromPage(readFromPage(frame.readText()))
            is SocketFrame.Binary -> Frame.read(frame.readBytes())?.let(browser::sound)
            else -> Unit
        }
    } finally {
        work.cancelAndJoin()
    }
}
