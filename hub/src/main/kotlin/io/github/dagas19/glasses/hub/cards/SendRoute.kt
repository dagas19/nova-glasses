package io.github.dagas19.glasses.hub.cards

import io.github.dagas19.glasses.hub.browser.onThisComputer
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray

private const val MAX_LETTERS = 2_000
private const val MAX_BYTES = MAX_LETTERS * 4L

/** For programs on this computer: POST `/send` with the text as body, GET `/status`. Both answer with a plain sentence. */
fun Route.sending(cards: TextCards, key: SendKey) = onThisComputer {
    post("/send") {
        if (!allowed(key)) return@post
        val body = call.receiveChannel().readBuffer(MAX_BYTES + 1).readByteArray()
        val text = plainText(body.decodeToString())
        when {
            body.size > MAX_BYTES || text.codePointCount(0, text.length) > MAX_LETTERS ->
                call.respondText("The text is too long. The most is $MAX_LETTERS letters.", status = HttpStatusCode.PayloadTooLarge)
            text.isEmpty() -> call.respondText("There is no text to send.", status = HttpStatusCode.BadRequest)
            else -> call.respondText(cards.send(text).say)
        }
    }
    get("/status") {
        if (!allowed(key)) return@get
        val newest = cards.newest()?.let { "The newest text: ${it.say}" } ?: "No text was sent in the last hour."
        call.respondText("The hub is running. $newest")
    }
}

private suspend fun RoutingContext.allowed(key: SendKey): Boolean {
    val allowed = key.opens(call.request.headers[HttpHeaders.Authorization])
    if (!allowed) call.respondText("Wrong key.", status = HttpStatusCode.Unauthorized)
    return allowed
}
