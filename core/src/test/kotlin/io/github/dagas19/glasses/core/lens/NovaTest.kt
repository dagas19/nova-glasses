package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Do
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Hears
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Trouble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovaTest {
    private val name = Listen(true, emptyList(), "en", captions = false)
    private val lines = Listen(true, emptyList(), "en")
    private val stop = Listen(false)

    private fun Wearer.worn(on: Boolean) = tell(LensEvent.Worn(on, now))

    @Test
    fun `the name is listened for by itself, as long as everything for it is there`() {
        val w = Wearer()
        assertTrue(w.microphoneOpen && w.scene.waves)
        assertEquals(listOf(name), w.listens)

        w.link(Link.SEARCHING)
        assertFalse(w.microphoneOpen)
        w.link(Link.CONNECTED)
        w.worn(false)
        assertFalse(w.microphoneOpen)
        w.worn(true)
        w.display(false)
        assertFalse(w.microphoneOpen)
        w.display(true)
        assertTrue(w.microphoneOpen)
        assertEquals(List(7) { if (it % 2 == 0) name else stop }, w.listens)
    }

    @Test
    fun `the name waits for the end of the first screens and for a display that is on`() {
        val w = Wearer(emptyMap())
        assertEquals(0, w.microphoneOpened)
        w.does(Move.TAP, Move.TAP)
        assertTrue(w.microphoneOpen)

        val dark = NovaLens(letters)
        dark.on(LensEvent.Started(welcomed, 0))
        val connected = LensEvent.FromHub(HubEvent.LinkChanged(Link.CONNECTED), 1)
        assertFalse(LensEffect.Microphone(true) in dark.on(connected))
    }

    @Test
    fun `Nova is switched off and on in the settings, and it is kept`() {
        val w = Wearer().apply { does(Move.FORWARD, Move.FORWARD, Move.TAP, Move.BACK, Move.BACK, Move.BACK, Move.BACK, Move.BACK, Move.TAP) }
        w.does(Move.BACK)
        assertFalse(w.microphoneOpen)
        assertEquals(LensEffect.Save("nova", "off"), w.saves.last())
        w.does(Move.FORWARD)
        assertTrue(w.microphoneOpen)
        assertEquals(LensEffect.Save("nova", "on"), w.saves.last())
    }

    @Test
    fun `a translation goes on with the same microphone and gives it back`() {
        val w = Wearer().apply { starts() }
        assertTrue(w.scene.has("Translating"))
        w.does(Move.TAP)
        assertTrue(w.words, w.scene.has("Paused") && w.scene.waves)
        w.does(Move.TAP, Move.DOUBLE_TAP)
        assertEquals(listOf(name, lines, name, lines, name), w.listens)
        assertEquals(1, w.microphoneOpened)
        assertTrue(w.microphoneOpen)
    }

    @Test
    fun `a microphone that does not open for the name is not shown, not told to the hub, and asked less and less`() {
        val w = Wearer(link = Link.SEARCHING).apply { microphoneTrouble = "Another app uses it."; link(Link.CONNECTED) }
        assertTrue(w.words, w.atHome && !w.scene.waves && !w.scene.has("Another app"))
        for ((i, wait) in listOf(20_000L, 60_000L, 60_000L, 60_000L).withIndex()) {
            w.after(wait - 1)
            assertEquals(i + 1, w.microphoneOpened)
            w.after(1)
            assertEquals(i + 2, w.microphoneOpened)
        }
        assertTrue(w.listens.isEmpty())
        w.microphoneTrouble = null
        w.after(60_000)
        assertTrue(w.microphoneOpen)
        assertEquals(listOf(name), w.listens)
    }

    @Test
    fun `a microphone without sound is asked less and less, one that worked soon again`() {
        val w = Wearer().apply { after(4_000); microphoneCloses("No sound."); after(20_000) }
        assertTrue(w.microphoneOpen)
        w.after(4_000)
        w.microphoneCloses("No sound.")
        w.after(59_999)
        assertFalse(w.microphoneOpen)
        w.after(1)
        assertTrue(w.microphoneOpen)
        w.after(20_000)
        w.microphoneCloses("Another app uses it.")
        w.after(20_000)
        assertTrue(w.microphoneOpen)
    }

    @Test
    fun `without Nova the hub hears it in a translation too`() {
        val w = Wearer(withoutNova).apply { starts() }
        assertEquals(listOf(lines.copy(nova = false)), w.listens)
    }

    @Test
    fun `a talk that ended by quiet says why, and then the name is listened for again`() {
        val w = threePeople().apply { microphoneCloses("Nobody spoke for 2 minutes.") }
        assertTrue(w.words, w.scene.has("Nobody spoke for 2 minutes."))
        assertFalse(w.microphoneOpen)
        w.after(20_000)
        assertTrue(w.microphoneOpen && w.atHome)
        w.does(Move.FORWARD)
        assertFalse(w.words, w.scene.has("microphone is off"))
        assertEquals(name, w.listens.last())
    }

    @Test
    fun `with a trouble of the engine the lens does not ask for the name`() {
        val ends = listOf<Wearer.() -> Unit>({ hub(Hears) }, { link(Link.SEARCHING); link(Link.CONNECTED) })
        for (end in ends) {
            val w = Wearer().apply { after(10_000); hub(Trouble("engine_quiet", "Nobody speaks.")) }
            assertTrue(w.words, w.scene.has("Say \"Nova\""))
            w.hub(Trouble("engine_down", "The translator does not answer."))
            assertTrue(w.words, w.scene.has("No Nova") && !w.scene.has("Say") && !w.scene.has("translator"))
            w.end()
            assertTrue(w.words, w.scene.has("Say \"Nova\""))
            assertTrue(w.dim)
        }
    }

    @Test
    fun `an answer opens over the screen and leaves it as it was`() {
        for (below in listOf(Wearer(), threePeople(), Wearer().apply { card("Hi"); does(Move.TAP) })) {
            val scene = below.scene
            below.nova(1, "")
            assertTrue(below.words, below.scene.has("What time is it") && below.scene.has("Thinking"))
            below.nova(1, "It is 11:20.")
            below.speaking(1, true)
            below.nova(1, "It is 11:20.", done = true)
            below.after(60_000)
            assertTrue("it is still heard", below.scene.has("It is 11:20."))
            assertFalse(below.dim)
            below.speaking(1, false)
            below.after(11_999)
            assertTrue(below.scene.has("It is 11:20."))
            below.after(1)
            assertEquals(scene.texts, below.scene.texts)
        }
    }

    @Test
    fun `an answer brings the light back`() {
        val w = Wearer().apply { after(30_000) }
        assertTrue(w.dim)
        w.nova(1, "")
        assertFalse(w.dim)
    }

    @Test
    fun `a tap stops the sound and leaves the words, a double tap ends both`() {
        val w = Wearer().apply { nova(1, "It is 11:20.", done = true); speaking(1, true); does(Move.TAP) }
        assertEquals(listOf(1), w.stopped)
        assertTrue(w.scene.has("It is 11:20."))
        w.after(12_000)
        assertTrue(w.atHome)

        w.nova(2, "It is")
        w.speaking(2, true)
        w.does(Move.DOUBLE_TAP)
        assertEquals(listOf(1, 2), w.stopped)
        w.nova(2, "It is 11:21.", done = true)
        assertTrue("what was closed stays closed", w.atHome)
        w.nova(3, "Yes.")
        assertTrue(w.scene.has("Yes."))
    }

    @Test
    fun `after the sound a tap closes a short answer`() {
        val w = Wearer().apply { nova(1, "It is"); does(Move.TAP) }
        assertTrue("not before all of it is there", w.scene.has("It is") && !w.scene.has("Tap to close"))
        w.nova(1, "It is 11:20.", done = true)
        w.speaking(1, true)
        w.speaking(1, false)
        assertTrue(w.words, w.scene.has("Tap to close"))
        w.does(Move.TAP)
        assertTrue(w.atHome)
    }

    @Test
    fun `a new question ends the sound of the old one`() {
        val w = Wearer().apply { nova(1, "It is 11:20.", done = true); speaking(1, true); nova(2, "", ask = "And in Oslo?") }
        assertEquals(listOf(1), w.stopped)
        assertTrue(w.words, w.scene.has("And in Oslo?") && !w.scene.has("11:20"))
    }

    @Test
    fun `a long answer follows its newest words, and then a tap turns the pages`() {
        val words = List(60) { "word$it" }
        val w = Wearer()
        for (n in 1..60) w.nova(1, words.take(n).joinToString(" ")).also { assertTrue(w.scene.has(words[n - 1])) }
        w.nova(1, words.joinToString(" "), done = true)
        w.does(Move.TAP)
        assertTrue(w.words, w.scene.has("word0") && w.scene.has("Page 1 of"))
        w.after(11_000)
        w.does(Move.TAP)
        assertTrue(w.words, w.scene.has("Page 2 of"))
        w.after(12_000)
        assertTrue(w.atHome)
    }

    @Test
    fun `an answer whose rest will never come goes away too, and comes back with the line`() {
        val w = Wearer().apply { nova(1, "It is"); link(Link.SEARCHING); after(12_000) }
        assertTrue(w.words, w.atHome)
        w.link(Link.CONNECTED)
        w.nova(1, "It is 11:20.", done = true)
        assertTrue(w.words, w.scene.has("It is 11:20."))
    }

    @Test
    fun `an answer that was stopped before its end goes away too`() {
        val w = Wearer().apply { nova(1, "It is"); speaking(1, true); does(Move.TAP); speaking(1, false); after(12_000) }
        assertTrue(w.words, w.atHome)
    }

    @Test
    fun `an empty answer that is done closes at once`() {
        val w = Wearer().apply { nova(1_798_000_000, "", ask = "") }
        assertTrue(w.words, w.scene.has("Thinking"))
        w.nova(1_798_000_000, "", done = true, ask = "")
        assertTrue(w.words, w.atHome)
        assertTrue(w.stopped.isEmpty())
    }

    @Test
    fun `a dark lens keeps no answer and no sound`() {
        val w = Wearer().apply { nova(1, "It is"); speaking(1, true); display(false); nova(1, "It is 11:20."); display(true) }
        assertEquals(listOf(1), w.stopped)
        assertFalse(w.scene.has("It is"))
    }

    @Test
    fun `translating starts and stops by a word from any screen`() {
        for (way in listOf(emptyArray(), arrayOf(Move.FORWARD, Move.FORWARD, Move.TAP), arrayOf(Move.DOUBLE_TAP))) {
            val w = Wearer().apply { does(*way); hub(Do("translate")) }
            assertTrue(w.words, w.scene.has("Tap to pause") && !w.dim)
            w.hub(Do("translate"))
            assertEquals(listOf(name, lines), w.listens)
            w.hub(Do("stop"))
            assertTrue(w.words, w.scene.has("Tap to start"))
            assertEquals(name, w.listens.last())
            assertEquals(1, w.microphoneOpened)
        }
    }

    @Test
    fun `a new text waits behind an answer`() {
        val w = Wearer().apply { nova(1, "Yes.", done = true); card("The build is ready") }
        assertTrue(w.sent.none { it is Got })
        w.does(Move.DOUBLE_TAP)
        assertTrue(w.scene.has("The build is ready"))
        assertEquals(1, w.sent.count { it is Got })
    }
}
