package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.fake.FakeTalkSession
import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.Person
import io.github.dagas19.glasses.core.wire.Ping
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Saving
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.Weather
import io.github.dagas19.glasses.core.wire.Who
import io.github.dagas19.glasses.hub.call.BrainEvent
import io.github.dagas19.glasses.hub.call.Call
import io.github.dagas19.glasses.hub.call.FakeBrain
import io.github.dagas19.glasses.hub.call.NoVoice
import io.github.dagas19.glasses.hub.call.TestWorker
import io.github.dagas19.glasses.hub.fake.FakeCards
import io.github.dagas19.glasses.hub.fake.FakeLink
import io.github.dagas19.glasses.hub.fake.FakeTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HubTest {
    private val cards = FakeCards()
    private val timer = FakeTimer()
    private val sessions = mutableListOf<FakeTalkSession>()
    private val worker = TestWorker()
    private val brain = FakeBrain()
    private val log = mutableListOf<String>()
    private var weather: Weather? = null
    private lateinit var heard: (EngineEvent.Words) -> Unit
    private val hub = Hub(
        cards,
        timer,
        log::add,
        { weather },
        { out, sound -> Call(brain, NoVoice, worker, { worker.now }, 7, out, sound) },
    ) { out, heard ->
        this.heard = heard
        FakeTalkSession(out).also { sessions += it }
    }

    private val silence = ShortArray(640)
    private val empty = Sync(emptyList(), emptyList(), emptyList())
    private val people = Who(listOf(Person(1, "A", 1, true)))

    private fun line(id: Int, dst: String = "Hello", open: Boolean = true) = Line(id, 1, "", dst, 100, open)

    @Test
    fun `the way to save power also holds for glasses that come later`() {
        val first = FakeLink("g1").also(hub::came)
        assertEquals(listOf(empty), first.sent)
        val how = Saving(together = 5)
        assertEquals(1, hub.saveBy(how))
        assertEquals(listOf(empty, how), first.sent)
        assertEquals(listOf(empty, how), FakeLink("g2").also(hub::came).sent)
    }

    @Test
    fun `each part gets what is meant for it`() {
        val link = FakeLink("g1").also(hub::came)
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        val place = Place(40, 100, 1, mapOf(1 to 0.8f), own = false)
        val quiet = Quiet(200, 200)
        val got = Got("card-7", "shown", 300)
        val answer = Answer("ask-7", "no", "tap")
        listOf(listen, place, quiet, got, answer).forEach { hub.message(link, it) }
        hub.sound(link, silence, 40)

        val session = sessions.single()
        assertEquals(listOf(listen), session.listens)
        assertEquals(listOf(place), session.places)
        assertEquals(listOf(quiet), session.quiets)
        assertEquals(listOf(40L), session.soundTimes)
        assertEquals(listOf(got), cards.gots)
        assertEquals(listOf(answer), cards.answers)
    }

    @Test
    fun `each lens has its own session`() {
        val one = FakeLink("g1").also(hub::came)
        val two = FakeLink("browser", local = true).also(hub::came)
        sessions[1].say(line(1))
        assertEquals(listOf(empty), one.sent)
        assertEquals(listOf(empty, line(1)), two.sent)
    }

    @Test
    fun `a lens that comes back in time goes on where it was`() {
        cards.cards = listOf(Card("card-7", "text", text = "Hi", priority = "normal", ttl = 60))
        val before = FakeLink("g1").also(hub::came)
        sessions.single().say(people)
        sessions.single().say(line(1))
        hub.gone(before)
        sessions.single().say(line(1, "Hello there", open = false))
        timer.pass(29_999)

        val after = FakeLink("g1").also(hub::came)
        timer.pass(60_000)
        assertFalse(sessions.single().closed)
        assertEquals(listOf(Sync(people.people, listOf(line(1, "Hello there", open = false)), cards.cards)), after.sent)
    }

    @Test
    fun `a new talk starts without the people and lines of the old one, the same talk keeps them`() {
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        fun comeBack() = FakeLink("g1").also(hub::came)

        val first = comeBack()
        hub.message(first, listen)
        sessions.single().say(people)
        sessions.single().say(line(1))
        val second = comeBack()
        hub.message(second, listen)
        val third = comeBack()
        assertEquals(listOf(Sync(people.people, listOf(line(1)), emptyList())), third.sent)

        hub.message(third, Listen(false))
        hub.message(third, listen)
        assertEquals(listOf(empty), comeBack().sent)
    }

    private fun hear(text: String) {
        heard(EngineEvent.Words(listOf(Word(text, null, null, "1", true, WordKind.AS_IS, "en"))))
        worker.settle()
    }

    @Test
    fun `only listening for Nova is no new talk, wanting captions again is one`() {
        val link = FakeLink("g1").also(hub::came)
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        hub.message(link, listen)
        sessions.single().say(line(1))
        hub.message(link, listen.copy(captions = false))
        assertEquals(listOf(line(1)), (FakeLink("g1").also(hub::came).sent.single() as Sync).lines)

        val now = FakeLink("g1").also(hub::came)
        hub.message(now, listen)
        assertEquals(listOf(empty), FakeLink("g1").also(hub::came).sent)
    }

    @Test
    fun `a lens that drops in the middle of an answer gets it, and nothing is asked twice`() {
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        val before = FakeLink("g1").also(hub::came)
        hub.message(before, listen)
        hear("Nova, what time is it?")
        hub.gone(before)
        brain.out(BrainEvent.Words("Noon."))
        brain.out(BrainEvent.Done)
        worker.forward(1_000)

        val after = FakeLink("g1").also(hub::came)
        hub.message(after, listen)
        worker.settle()
        assertEquals(listOf(empty, Nova(7, "what time is it?", "Noon.", true)), after.sent)
        assertEquals(listOf(7 to 0), after.sounds)
        assertEquals(1, brain.asked.size)

        hub.message(after, Got("nova-7", "spoken", 500))
        hear("And in Oslo?")
        assertEquals("And in Oslo?", brain.asked.last())
        assertTrue(cards.gots.isEmpty())
    }

    @Test
    fun `nobody listens for the name when the wearer does not want it, or stopped the answer and says nothing new`() {
        val listen = Listen(true, listOf("tl"), "en", "mic8")
        val link = FakeLink("g1").also(hub::came)
        hub.message(link, listen.copy(nova = false))
        hear("Nova, what time is it?")
        assertTrue(brain.asked.isEmpty())

        hub.message(link, listen)
        hear("Nova, what time is it?")
        hub.message(link, Got("nova-7", "stopped", 500))
        worker.settle()
        assertEquals(1, brain.stops)
        hear("Let us go.")
        assertEquals(1, brain.asked.size)
    }

    @Test
    fun `when a lens stays away its call ends too`() {
        hub.gone(FakeLink("g1").also(hub::came))
        timer.pass(30_000)
        worker.settle()
        assertTrue(brain.closed)
    }

    @Test
    fun `a new lens gets the newest weather`() {
        assertFalse(hub.hasLens())
        weather = Weather(-3)
        val link = FakeLink("g1").also(hub::came)
        assertEquals(listOf(empty, Weather(-3)), link.sent)
        assertTrue(hub.hasLens())
        hub.gone(link)
        assertFalse(hub.hasLens())
    }

    @Test
    fun `the log counts what was heard and never holds a word`() {
        val link = FakeLink("g1").also(hub::came)
        hub.sound(link, silence, 40)
        hear("Mango")
        timer.pass(10_000)
        assertEquals(listOf("g1: heard 0.0 s, -99 dB, peak -99 dB; en 1 as it is"), log)
    }

    @Test
    fun `a lens that leaves twice gets the full time again`() {
        FakeLink("g1").also(hub::came).also(hub::gone)
        timer.pass(20_000)
        FakeLink("g1").also(hub::came).also(hub::gone)
        timer.pass(20_000)
        assertFalse(sessions.single().closed)
        timer.pass(10_000)
        assertTrue(sessions.single().closed)
    }

    @Test
    fun `after 30 s a lens starts from nothing`() {
        val before = FakeLink("g1").also(hub::came)
        sessions.single().say(line(1))
        hub.gone(before)
        timer.pass(30_000)
        assertTrue(sessions.single().closed)

        val after = FakeLink("g1").also(hub::came)
        assertEquals(2, sessions.size)
        assertEquals(listOf(empty), after.sent)
    }

    @Test
    fun `a newer link with the same id takes the place of the older one`() {
        val old = FakeLink("g1").also(hub::came)
        val new = FakeLink("g1").also(hub::came)
        hub.sound(old, silence, 40)
        hub.message(old, Got("card-7", "shown", 50))
        hub.gone(old)
        timer.pass(30_000)
        sessions.single().say(line(1))

        assertEquals(listOf(empty, Bye("replaced")), old.sent)
        assertEquals(listOf(empty, line(1)), new.sent)
        assertTrue(sessions.single().soundTimes.isEmpty() && cards.gots.isEmpty())
        assertFalse(sessions.single().closed)
    }

    @Test
    fun `only connected lenses count when something goes to all`() {
        assertEquals(0, hub.sendToAll(Ping(1)))
        val one = FakeLink("g1").also(hub::came)
        val two = FakeLink("g2").also(hub::came)
        assertEquals(2, hub.sendToAll(Ping(2)))
        hub.gone(two)
        assertEquals(1, hub.sendToAll(Ping(3)))
        assertEquals(listOf(empty, Ping(2), Ping(3)), one.sent)
        assertEquals(listOf(empty, Ping(2)), two.sent)
    }

    @Test
    fun `only the newest lines are kept for a lens that comes back`() {
        val before = FakeLink("g1").also(hub::came)
        (1..60).forEach { sessions.single().say(line(it)) }
        hub.gone(before)
        val after = FakeLink("g1").also(hub::came)
        assertEquals((11..60).toList(), (after.sent.single() as Sync).lines.map { it.id })
    }
}
