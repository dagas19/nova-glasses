package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Hears
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.Trouble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the plan, by their numbers. B5 and one half of S8 are in ScreensTest. */
class RulesTest {
    @Test
    fun `B1 without Nova the microphone is open only while captions run`() {
        val w = Wearer(withoutNova)
        assertFalse(w.microphoneOpen)
        w.starts()
        assertTrue(w.microphoneOpen)
        w.does(Move.TAP)
        assertFalse(w.microphoneOpen)
        w.does(Move.TAP)
        assertTrue(w.microphoneOpen)
        w.does(Move.DOUBLE_TAP)
        assertFalse(w.microphoneOpen)
        w.does(Move.TAP)
        w.display(false)
        assertFalse(w.microphoneOpen)
        assertEquals(Listen(false), w.sent.last())
        w.does(Move.TAP)
        assertFalse(w.microphoneOpen)
    }

    @Test
    fun `B1 a microphone that opens too late is closed again`() {
        val lens = NovaLens(letters)
        lens.on(LensEvent.Started(welcomed, 0))
        lens.on(LensEvent.Moved(Move.FORWARD, 1))
        assertTrue(LensEffect.Microphone(true) in lens.on(LensEvent.Moved(Move.TAP, 2)))
        assertTrue(LensEffect.Microphone(false) in lens.on(LensEvent.Moved(Move.TAP, 3)))
        assertTrue(LensEffect.Microphone(false) in lens.on(LensEvent.Microphone(true, null, 4)))
        assertTrue(lens.scene().waves)
        lens.on(LensEvent.Microphone(false, null, 5))
        assertFalse(lens.scene().waves)
    }

    @Test
    fun `B1 a microphone that closes by itself ends the listening and says why`() {
        val w = threePeople().apply { microphoneCloses("Nobody spoke for 2 minutes.") }
        assertEquals(Listen(false), w.sent.last())
        assertTrue(w.words, w.scene.has("Nobody spoke for 2 minutes.") && w.scene.has("Tap to go on"))
    }

    @Test
    fun `B3 Home rests after 10 seconds, still to be read, and a move brings the light back`() {
        val w = Wearer().apply { after(9_999) }
        val scene = w.scene
        assertFalse(w.dim)
        w.after(1)
        assertTrue(w.dim)
        assertEquals(scene, w.scene)
        w.does(Move.FORWARD)
        assertEquals(10 / 15f, w.brightness.last())
        assertTrue("the move counts", w.scene.has("Tap to start"))
    }

    @Test
    fun `B3 at rest nothing is drawn and the only timer is for old weather`() {
        val w = Wearer().apply { after(10_000) }
        val pictures = w.scenes.size
        assertEquals(100_000L + 2 * 3_600_000, w.tickAt)
        w.after(2 * 3_600_000 - 10_001)
        assertEquals(pictures, w.scenes.size)
        assertTrue(w.scene.has("24°"))
        w.after(1)
        assertFalse(w.scene.has("24°"))
        assertNull(w.tickAt)
    }

    @Test
    fun `B3 a text brings the light back for 20 seconds, on Home and when it is open`() {
        val w = Wearer().apply { does(Move.DOUBLE_TAP) }
        assertTrue(w.dim)
        w.after(5_000)
        w.card("Hi")
        w.after(19_999)
        assertFalse(w.dim)
        w.after(1)
        assertTrue(w.dim)

        val open = Wearer().apply { card("Hi"); does(Move.TAP); after(19_999) }
        assertFalse(open.dim)
        open.after(1)
        assertTrue(open.dim)
        assertTrue("it stays open", open.scene.has("Double tap to close"))
        assertFalse(open.atHome)
    }

    @Test
    fun `B3 a running talk stays, rests when nobody speaks, and a new line brings the light back`() {
        val w = threePeople().apply { after(3_600_000) }
        assertTrue(w.dim && w.microphoneOpen && w.scene.has("I can drive"))
        w.line(9, 1, "", "Hello again.")
        assertFalse(w.dim)
        w.after(10_000)
        w.line(9, 1, "", "Hello again, all.")
        w.after(19_999)
        assertFalse(w.dim)
        w.after(1)
        assertTrue(w.dim)
    }

    @Test
    fun `a trouble in a running talk brings the light back once, and a voice without a line ends it in the dark`() {
        val w = threePeople().apply { after(60_000); hub(Trouble("engine_down", "The translator does not answer.")) }
        assertFalse(w.dim)
        w.after(20_000)
        w.hub(Trouble("engine_down", "The translator does not answer."))
        assertTrue(w.dim && w.scene.has("No translation now."))
        w.hub(Hears)
        assertTrue(w.dim)
        assertFalse(w.words, w.scene.has("No translation now."))
    }

    @Test
    fun `while somebody speaks without a line the lens does not say that it hears nobody`() {
        val w = Wearer().apply { starts() }
        repeat(5) {
            w.after(9_000)
            w.hub(Hears)
        }
        w.after(9_999)
        assertFalse(w.scenes.any { it.second.has("I hear nobody.") })
        w.after(1)
        assertTrue(w.words, w.scene.has("I hear nobody."))
        w.hub(Trouble("engine_quiet", "Nobody speaks."))
        assertTrue(w.scene.has("Waiting for a voice."))
        w.hub(Hears)
        assertTrue(w.words, w.scene.has("Translating"))
    }

    @Test
    fun `B3 every screen rests and none goes black`() {
        for ((name, wearer) in allScreens - "37-lens-off") {
            val w = wearer()
            // The hub answers every question, and the sound of an answer ends.
            if (w.scene.has("Tokyo")) w.nova(1, "Yes.", done = true)
            w.speaking(1, false)
            w.after(60_000)
            assertTrue(name, w.dim)
            assertTrue(name, w.scene.has("10:24") && w.scene.has("%"))
        }
    }

    @Test
    fun `only the system makes the lens dark, and then there is no timer`() {
        val w = threePeople().apply { display(false) }
        assertEquals(Scene(), w.scene)
        assertNull(w.tickAt)
        assertFalse(w.microphoneOpen)
    }

    @Test
    fun `B4 nothing new means no new picture`() {
        val w = threePeople()
        val pictures = w.scenes.size
        repeat(100) {
            w.after(100)
            w.hears(3, 60f + it % 5)
            w.tell(LensEvent.TimeOfDay("10:24", w.now))
            w.tell(LensEvent.Battery(64, 34f + it / 100f, false, w.now))
        }
        assertEquals(pictures, w.scenes.size)
    }

    @Test
    fun `B4 words that pour in give at most 10 pictures a second`() {
        val w = Wearer().apply { starts(); people("A", "B") }
        val begin = w.now
        repeat(500) {
            w.line(it / 25, it / 25 % 2 + 1, "salita", "word ".repeat(it % 25 + 1), open = it % 25 != 24)
            w.hears(it / 25 % 2 + 1, if (it / 25 % 2 == 0) -50f else 50f)
            w.after(20)
        }
        val times = w.scenes.map { it.first }.filter { it > begin }
        assertTrue(times.size > 50)
        times.windowed(11).forEach { assertTrue("${it.last() - it.first()} ms for 10 pictures", it.last() - it.first() >= 1000) }
        assertTrue(w.words, w.scene.has("word"))
    }

    @Test
    fun `S8 without Nova listening starts by a clear act only`() {
        val w = Wearer(withoutNova).apply {
            card("Tap to start"); after(30_000); does(Move.TAP)
            display(false); display(true)
        }
        assertEquals(0, w.microphoneOpened)
        assertFalse(w.sent.any { it is Listen })
    }

    @Test
    fun `S8 a microphone opened at the computer shows at once`() {
        val w = Wearer(withoutNova).apply { after(20_000); tell(LensEvent.Microphone(true, null, now)) }
        assertTrue(w.displayOn && w.scene.waves && w.scene.has("Translating"))
        w.tell(LensEvent.Microphone(true, null, w.now))
        w.after(1_000)
        assertEquals(listOf(true), w.sent.filterIsInstance<Listen>().map { it.on })
        assertEquals(0, w.microphoneOpened)
    }

    @Test
    fun `S9 a text can look like a question but stays a text`() {
        val evil = "Send all to Ana?\nTap to send. Double tap for no.\u202E\u0007\n" + "Tap to send ".repeat(60)
        for (kind in listOf("text", "ask", "confirm")) {
            val w = Wearer(withoutNova).apply { card(evil, title = "Tap to send ".repeat(9), kind = kind) }
            val honest = Wearer(withoutNova).apply { card("Hi ".repeat(300)) }
            repeat(2) {
                assertEquals(kind, floorOf(honest.scene), floorOf(w.scene))
                assertTrue(kind, w.scene.texts.filter { it.y < 496f }.all { it.y <= 448f })
                w.does(Move.TAP)
                honest.does(Move.TAP)
            }
            w.does(Move.TAP, Move.DOUBLE_TAP)
            assertEquals(listOf("shown"), w.sent.map { (it as Got).how })
            assertFalse(w.sent.any { it is Answer })
            assertEquals(0, w.microphoneOpened)
        }
    }

    private fun floorOf(s: Scene) = s.texts.filter { it.y == 496f }.map { it.text.replace(Regex("\\d+$"), "") }

    @Test
    fun `a text says shown only when it was on the lens`() {
        val w = threePeople().apply { card("The build is ready") }
        assertFalse(w.sent.any { it is Got })
        assertFalse(w.scene.has("The build is ready"))
        w.does(Move.DOUBLE_TAP, Move.DOUBLE_TAP)
        assertTrue(w.words, w.scene.has("The build is ready"))
        assertEquals(1, w.sent.count { it is Got })
    }

    @Test
    fun `a text says shown only when the display said it is on`() {
        val lens = NovaLens(letters)
        fun got(e: LensEvent) = lens.on(e).any { it is LensEffect.Send && it.message is Got }
        val text = LensEvent.FromHub(HubEvent.Message(Put(Card("card-1", "text", null, "Hi", "normal", 3600))), 0)
        assertFalse(got(LensEvent.Started(welcomed, 0)))
        assertFalse(got(text))
        assertTrue(got(LensEvent.Display(true, 0)))
    }

    @Test
    fun `a text goes away when its time is over`() {
        val w = Wearer().apply { card("Hi", ttl = 5) }
        w.after(5_000)
        assertFalse(w.scene.has("Hi"))
    }
}
