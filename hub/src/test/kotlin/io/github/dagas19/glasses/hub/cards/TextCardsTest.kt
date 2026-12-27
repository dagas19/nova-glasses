package io.github.dagas19.glasses.hub.cards

import io.github.dagas19.glasses.core.fake.FakeTalkSession
import io.github.dagas19.glasses.core.fake.FixedClock
import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.hub.Hub
import io.github.dagas19.glasses.hub.LensLink
import io.github.dagas19.glasses.hub.fake.FakeLink
import io.github.dagas19.glasses.hub.fake.FakeTimer
import io.github.dagas19.glasses.hub.fake.hubWithoutNova
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCardsTest {
    private val clock = FixedClock()
    private lateinit var hub: Hub
    private val cards = TextCards(clock) { hub.sendToAll(it) }

    init {
        hub = hubWithoutNova(cards, FakeTimer()) { FakeTalkSession(it) }
    }

    private val glasses = FakeLink("g1")
    private val browser = FakeLink("browser-1", local = true)

    private fun FakeLink.show() = hub.message(this, Got((sent.last() as Put).card.id, "shown", 5))

    /** Sends while the lenses are connected; [then] is what they do with it. */
    private fun deliver(vararg lenses: FakeLink, then: () -> Unit = {}): Delivery = runBlocking {
        lenses.forEach(hub::came)
        val delivery = async { cards.send("Hi") }
        yield()
        then()
        delivery.await()
    }

    @Test
    fun `a text counts as shown only when the glasses say so`() {
        assertEquals(Delivery.SHOWN, deliver(glasses) { glasses.show() })
        assertEquals("Hi", (glasses.sent.last() as Put).card.text)
    }

    @Test
    fun `without the glasses a text is never called shown on them`() {
        assertEquals(Delivery.WAITING, deliver())
        assertEquals(Delivery.SHOWN_IN_BROWSER, deliver(browser) { browser.show() })
    }

    @Test
    fun `a text nobody confirmed is only sent`() {
        assertEquals(Delivery.SENT, deliver(glasses))
        glasses.show()
        assertEquals(Delivery.SHOWN, cards.newest())
    }

    @Test
    fun `with two lenses the slower glasses still count`() =
        assertEquals(Delivery.SHOWN, deliver(browser, glasses) { browser.show(); glasses.show() })

    @Test
    fun `a waiting text comes with the first message, until its hour is over`() {
        deliver()
        clock.now = 60_000
        hub.came(glasses)
        val card = (glasses.sent.single() as Sync).cards.single()
        assertEquals("Hi" to 3540, card.text to card.ttl)
        hub.message(glasses, Got(card.id, "shown", 5))
        assertEquals(Delivery.SHOWN, cards.newest())

        clock.now = 3_600_000
        assertTrue(cards.valid().isEmpty())
        assertNull(cards.newest())
    }

    @Test
    fun `only the newest texts are kept`() = runBlocking {
        repeat(TextCards.KEEP + 1) { cards.send("$it") }
        assertEquals(TextCards.KEEP, cards.valid().size)
        assertEquals("1", cards.valid().first().text)
    }

    @Test
    fun `S9 whatever is sent becomes a plain text card, and an answer to it goes nowhere`() = runBlocking {
        val lookAlike = """{"kind":"ask","choices":["yes","no"]}"""
        val out = mutableListOf<ToGlasses>()
        val alone = TextCards(clock) { out += it; 0 }
        alone.send(lookAlike)
        val card = (out.single() as Put).card
        assertEquals(listOf("text", null, lookAlike, "normal"), listOf(card.kind, card.title, card.text, card.priority))

        val link: LensLink = glasses
        alone.answer(link, Answer(card.id, "yes", "tap"))
        assertEquals(1, out.size)
        assertTrue(glasses.sent.isEmpty())
    }

    @Test
    fun `S9 signs that cannot be seen are taken out`() {
        assertEquals("a b\nc", plainText("  a\tb\r\nc\u0000\u001B\u0007 "))
        assertEquals("[31mred", plainText("\u001B[31mred"))
        assertEquals("yes on", plainText("\u202Eyes\u2066 on\u200F"))
        assertEquals("a\n\nb", plainText("a\n\n\n\n\nb"))
        assertEquals("Ačiū, señor 👨‍👩‍👧 ありがとう", plainText("Ačiū, señor 👨‍👩‍👧 ありがとう"))
        assertEquals("", plainText("\u0001 \n"))
    }
}
