package io.github.dagas19.glasses.hub.cards

import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.hub.Cards
import io.github.dagas19.glasses.hub.LensLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** How far a text came. [say] = the sentence for its sender. */
enum class Delivery(val say: String) {
    SHOWN("Shown on the glasses."),
    SHOWN_IN_BROWSER("Shown in the browser lens. Still waiting for the glasses."),
    SENT("Sent, but not shown yet."),
    WAITING("Waiting for the glasses. The text is kept for one hour."),
}

/**
 * Texts from this computer, kept in memory until their hour is over.
 * [clock] = milliseconds that go on while the computer sleeps, or an old text would come out as a new one.
 * [toAll] gives a message to every connected lens and returns how many there were.
 */
class TextCards(private val clock: () -> Long, private val toAll: (ToGlasses) -> Int) : Cards {
    private class Sent(val card: Card, val until: Long) {
        @Volatile
        var reached = 0

        /** The lenses that showed it: id and whether it is a browser. */
        val shownBy = MutableStateFlow(emptyMap<String, Boolean>())

        fun delivery() = when {
            shownBy.value.containsValue(false) -> Delivery.SHOWN
            shownBy.value.isNotEmpty() -> Delivery.SHOWN_IN_BROWSER
            reached > 0 -> Delivery.SENT
            else -> Delivery.WAITING
        }
    }

    private val lock = Any()
    private val all = ArrayDeque<Sent>()

    override fun valid(): List<Card> = kept().map { it.card.copy(ttl = secondsLeft(it)) }

    override fun got(link: LensLink, g: Got) {
        if (g.how != "shown") return
        kept().find { it.card.id == g.id }?.shownBy?.update { it + (link.id to link.local) }
    }

    /** A text asks nothing, so there is no answer to pass on. */
    override fun answer(link: LensLink, a: Answer) = Unit

    /** Waits a moment for the lenses to say that they show it. [text] is already clean. */
    suspend fun send(text: String): Delivery {
        val id = "card-${UUID.randomUUID().toString().take(8)}"
        val sent = Sent(Card(id, "text", text = text, priority = "normal", ttl = TTL_S), clock() + TTL_S * 1000L)
        synchronized(lock) {
            all += sent
            if (all.size > KEEP) all.removeFirst()
        }
        val reached = toAll(Put(sent.card))
        sent.reached = reached
        withTimeoutOrNull(WAIT_MS) { sent.shownBy.first { it.size >= reached } }
        return sent.delivery()
    }

    /** How the newest text did, null when none is kept. */
    fun newest(): Delivery? = kept().lastOrNull()?.delivery()

    private fun kept(): List<Sent> = synchronized(lock) {
        all.removeAll { it.until <= clock() }
        all.toList()
    }

    private fun secondsLeft(sent: Sent) = ((sent.until - clock() + 999) / 1000).toInt()

    companion object {
        const val TTL_S = 3600
        const val KEEP = 50
        const val WAIT_MS = 1_000L
    }
}
