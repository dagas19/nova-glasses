package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.lens.NovaLens
import io.github.dagas19.glasses.core.lines.TalkLines
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.hub.browser.BrowserSettings
import io.github.dagas19.glasses.hub.browser.browserLens
import io.github.dagas19.glasses.hub.cards.SendKey
import io.github.dagas19.glasses.hub.cards.TextCards
import io.github.dagas19.glasses.hub.cards.sending
import io.github.dagas19.glasses.hub.line.LINE_PORT
import io.github.dagas19.glasses.hub.line.startLine
import io.github.dagas19.glasses.hub.pairing.openPairing
import io.github.dagas19.glasses.hub.pairing.projectFolder
import io.github.dagas19.glasses.net.engine.ThreadWorker
import io.github.dagas19.glasses.net.engine.replay.ReplayEngine
import io.github.dagas19.glasses.net.engine.replay.SavedTalk
import io.github.dagas19.glasses.net.engine.soniox.SonioxEngine
import io.github.dagas19.glasses.net.session.EngineTalkSession
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import okhttp3.OkHttpClient

private const val HOST = "127.0.0.1"
private const val PORT = 8480
private const val SAMPLE_TALK = "/sample/at-the-table.jsonl"

/** Lets real glasses in. Only when asked, because then other computers in the network can reach this one. */
private const val WITH_GLASSES = "--glasses"

fun main(args: Array<String>) {
    val clock = { System.nanoTime() / 1_000_000 }
    val worker = ThreadWorker("talks")
    val live = engineKey()?.let { SonioxEngine(it, OkHttpClient(), worker) }
    val engines = Engines(ReplayEngine(SavedTalk.read(resource(SAMPLE_TALK)), worker, clock), live)

    lateinit var hub: Hub
    val cards = TextCards(System::currentTimeMillis) { hub.sendToAll(it) }
    hub = Hub(cards, { ms, work -> worker.after(ms, work) }) { out ->
        EngineTalkSession(engines, TalkLines(), worker, clock, out)
    }

    val sendKey = SendKey.from(SendKey.usualFile())
    val browser = BrowserSettings(clock, Listen(on = true, to = "en")) { live != null }
    embeddedServer(Netty, port = PORT, host = HOST) {
        install(WebSockets)
        routing {
            browserLens(hub, browser) { widths -> NovaLens(widths) }
            sending(cards, sendKey)
        }
    }.start()
    if (WITH_GLASSES in args) {
        startLine(hub, openPairing(projectFolder(), LINE_PORT), log = ::println)
        println("Ready for the glasses.")
    }

    println("Open http://$HOST:$PORT in your browser. Stop with Ctrl+C.")
    Thread.currentThread().join()
}

private fun resource(path: String): String =
    checkNotNull(Hub::class.java.getResource(path)) { "$path is missing in the program" }.readText()
