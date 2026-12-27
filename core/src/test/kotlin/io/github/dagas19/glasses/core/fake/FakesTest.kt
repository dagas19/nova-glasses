package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.direction.PlaceTag
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Pong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FakesTest {
    private val silence = ShortArray(640)

    @Test
    fun `the engine answers when the sound has come far enough`() {
        val hello = EngineEvent.Words(listOf(Word("kumusta", 0, 300, "1", true, WordKind.ORIGINAL, "tl")))
        val heard = mutableListOf<EngineEvent>()
        val stream = FakeEngine(listOf(SavedAnswer(80, hello))).open(EngineSetup(listOf("tl"), "en"), heard::add)

        stream.sound(silence, 40)
        assertTrue(heard.isEmpty())
        stream.sound(silence, 80)
        stream.finishNow()
        assertEquals(listOf(hello, EngineEvent.Finished), heard)

        stream.close()
        assertThrows(IllegalStateException::class.java) { stream.sound(silence, 120) }
    }

    @Test
    fun `the finder gives each place once, after its sound`() {
        val tag = PlaceTag(Place(0, 100, 1, mapOf(1 to 0.9f), own = false), turn = -40f)
        val finder = FakeFinder(listOf(tag))

        finder.sound(Array(4) { silence }, 40)
        assertTrue(finder.take().isEmpty())
        finder.sound(Array(4) { silence }, 120)
        assertEquals(listOf(tag), finder.take())
        assertTrue(finder.take().isEmpty())
    }

    @Test
    fun `the line keeps what was sent and hands on what the hub says`() {
        val events = mutableListOf<HubEvent>()
        val line = FakeLine(events::add)

        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        line.send(Pong(5, 9))
        line.sound(silence, 40)
        assertEquals(listOf(HubEvent.LinkChanged(Link.CONNECTED)), events)
        assertEquals(listOf(Pong(5, 9)), line.sent)
        assertEquals(listOf(40L), line.soundTimes)
    }
}
