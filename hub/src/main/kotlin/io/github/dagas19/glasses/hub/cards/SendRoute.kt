package io.github.dagas19.glasses.hub.cards

import io.github.dagas19.glasses.core.wire.Saving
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

/** The glasses send a sound at least once a second. */
private const val MOST_TOGETHER = 25

/** The names that the glasses give to their ways to open the microphone. */
private val MICS = setOf("mic8", "mic4", "mic1", "mic1-48k")

/**
 * For programs on this computer: POST `/send` with the text as body, POST `/power` with for example
 * `awake=true together=5 mic=mic1` (what is missing is as usual), GET `/status`. All answer with a plain sentence.
 */
fun Route.sending(cards: TextCards, key: SendKey, saveBy: (Saving) -> Int) = onThisComputer {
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
    post("/power") {
        if (!allowed(key)) return@post
        val how = savingOf(call.receiveChannel().readBuffer(MAX_BYTES).readByteArray().decodeToString())
        if (how == null) {
            call.respondText("Use: awake=true together=1 mic=mic8", status = HttpStatusCode.BadRequest)
        } else {
            call.respondText("Given to ${saveBy(how)} connected: $how")
        }
    }
    get("/status") {
        if (!allowed(key)) return@get
        val newest = cards.newest()?.let { "The newest text: ${it.say}" } ?: "No text was sent in the last hour."
        call.respondText("The hub is running. $newest")
    }
}

/** Null when something in it is not known. */
internal fun savingOf(text: String): Saving? {
    var how = Saving()
    for (word in text.split(' ', '\n').filter(String::isNotEmpty)) {
        val value = word.substringAfter('=', "")
        how = when (word.substringBefore('=')) {
            "awake" -> how.copy(awake = value.toBooleanStrictOrNull() ?: return null)
            "together" -> how.copy(together = value.toIntOrNull()?.takeIf { it in 1..MOST_TOGETHER } ?: return null)
            "mic" -> how.copy(mic = value.takeIf(MICS::contains) ?: return null)
            else -> return null
        }
    }
    return how
}

private suspend fun RoutingContext.allowed(key: SendKey): Boolean {
    val allowed = key.opens(call.request.headers[HttpHeaders.Authorization])
    if (!allowed) call.respondText("Wrong key.", status = HttpStatusCode.Unauthorized)
    return allowed
}
