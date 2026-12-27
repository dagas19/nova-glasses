package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Do
import io.github.dagas19.glasses.core.wire.Listen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOME = "home"
private const val READY = "Tap to start"
private const val RUNNING = "Tap to pause"
private const val PAUSED = "Tap to go on"
private const val STATUS = "Tap for settings"
private const val PICK = "Tap to change"
private const val CHANGE = "Tap when done"
private const val HELLO = "Hello."
private const val THREE = "Tap to begin"
private const val TEXT = "Tap for more"
private const val MARK = "mark"
private const val REST = "rest"

class MovesTest {
    private val long = "word ".repeat(80)

    /** From, the way there, then what tap, double tap, forward, back and long press lead to. */
    private val table: List<Pair<() -> Wearer, List<String>>> = listOf(
        { Wearer(emptyMap()) } to listOf(THREE, REST, THREE, MARK, MARK),
        { Wearer(emptyMap()).apply { does(Move.TAP) } } to listOf(HOME, HELLO, MARK, HELLO, MARK),
        { Wearer() } to listOf(MARK, REST, READY, MARK, MARK),
        { Wearer().apply { card(long) } } to listOf(TEXT, REST, READY, MARK, MARK),
        { Wearer().apply { card(long); does(Move.TAP) } } to listOf("Page 2 of 7", HOME, MARK, MARK, MARK),
        { Wearer().apply { card("Hi"); does(Move.TAP) } } to listOf(MARK, HOME, MARK, MARK, MARK),
        { Wearer().apply { does(Move.FORWARD) } } to listOf(RUNNING, HOME, STATUS, HOME, MARK),
        { Wearer(link = Link.NOT_PAIRED).apply { does(Move.FORWARD) } } to listOf(MARK, HOME, STATUS, HOME, MARK),
        { Wearer().apply { starts(); line(1, 1, "", "Hello there.", open = false); after(200) } } to listOf(PAUSED, READY, MARK, MARK, MARK),
        { threePeople() } to listOf(PAUSED, READY, MARK, "newer", MARK),
        { long(threePeople()) } to listOf(PAUSED, READY, MARK, "newer", MARK),
        { long(threePeople()).apply { does(Move.BACK, Move.BACK) } } to listOf(PAUSED, READY, "newer", "newer", MARK),
        { long(threePeople()).apply { does(Move.TAP) } } to listOf(RUNNING, READY, MARK, "newer", MARK),
        { Wearer().apply { does(Move.FORWARD, Move.FORWARD) } } to listOf(PICK, HOME, MARK, READY, MARK),
        { Wearer().apply { does(Move.FORWARD, Move.FORWARD, Move.TAP) } } to listOf(CHANGE, STATUS, MARK, PICK, MARK),
        { Wearer().apply { does(Move.FORWARD, Move.FORWARD, Move.TAP, Move.TAP) } } to listOf(PICK, PICK, "11 of 15", "9 of 15", MARK),
    )

    private fun long(w: Wearer) = w.apply {
        repeat(12) {
            after(3000)
            line(10 + it, it % 2 + 1, "", "This is what was said as number $it.", open = false)
        }
        after(3000)
    }

    @Test
    fun `every move on every screen does what the table says, and something is always seen`() {
        table.forEachIndexed { row, (wearer, expected) ->
            Move.entries.zip(expected).forEach { (move, leadsTo) ->
                val w = wearer()
                val before = w.scene
                w.does(move)
                val place = "row $row, $move"
                assertNotEquals(place, before, w.scene)
                when (leadsTo) {
                    MARK -> {
                        assertEquals(place, before.texts, w.scene.texts)
                        w.after(700)
                        assertEquals(place, before, w.scene)
                    }
                    REST -> assertTrue(place, w.dim)
                    HOME -> assertTrue("$place: ${w.words}", w.atHome)
                    else -> assertTrue("$place: ${w.words}", w.scene.has(leadsTo))
                }
            }
        }
    }

    @Test
    fun `with the lens off only a tap does something, and it only wakes`() {
        for (move in Move.entries - Move.TAP) {
            val w = Wearer().apply { display(false); does(move) }
            assertFalse("$move", w.displayOn)
        }
        val w = Wearer().apply { display(false); does(Move.TAP) }
        assertTrue(w.displayOn)
        assertTrue(w.words, w.scene.has(READY))
        assertTrue(w.listens.none { it.on && it.captions })
    }

    @Test
    fun `waking lands on what was in use in the last 10 minutes`() {
        val soon = threePeople().apply { does(Move.TAP); display(false); after(500_000); does(Move.TAP) }
        assertTrue(soon.words, soon.scene.has(PAUSED) && soon.scene.has("I can drive"))
        val late = threePeople().apply { does(Move.TAP); display(false); after(700_000); does(Move.TAP) }
        assertTrue(late.words, late.scene.has(READY))
    }

    @Test
    fun `a paused talk rests at Home and waits 10 minutes behind the next swipe`() {
        val soon = threePeople().apply { does(Move.TAP); after(500_000) }
        assertTrue(soon.words, soon.atHome && soon.dim)
        soon.does(Move.FORWARD)
        assertTrue(soon.words, soon.scene.has(PAUSED) && soon.scene.has("I can drive"))
        val late = threePeople().apply { does(Move.TAP); after(700_000); does(Move.FORWARD) }
        assertTrue(late.words, late.scene.has(READY))
    }

    @Test
    fun `the first run comes once`() {
        val w = Wearer(emptyMap()).apply { does(Move.TAP, Move.TAP) }
        assertTrue(Wearer(w.saves.associate { it.name to it.value }).atHome)
    }

    @Test
    fun `settings are kept, shown and sent`() {
        val w = Wearer().apply { does(Move.FORWARD, Move.FORWARD, Move.TAP, Move.TAP, Move.FORWARD, Move.TAP) }
        assertEquals(11 / 15f, w.brightness.last())
        w.does(Move.BACK, Move.BACK, Move.BACK, Move.BACK, Move.TAP)
        repeat(4) { w.does(Move.FORWARD) }
        w.does(Move.TAP, Move.DOUBLE_TAP, Move.BACK, Move.TAP)
        assertEquals(Listen(true, listOf("tl", "en"), "en"), w.sent.last())

        val next = Wearer(welcomed + w.saves.associate { it.name to it.value }).apply { does(Move.FORWARD) }
        assertTrue(next.words, next.scene.has("From: Tagalog"))
        assertEquals(11 / 15f, next.brightness.last())
    }

    @Test
    fun `the whole picture goes up and down, and stays there`() {
        val w = Wearer()
        val before = w.scene
        w.hub(Do("up"))
        assertEquals(before.texts.map { it.y - 32 }, w.scene.texts.map { it.y })
        assertEquals(before.strokes.first().points.first().y - 32, w.scene.strokes.first().points.first().y)
        assertEquals(LensEffect.Save("height", "6"), w.saves.last())
        val next = Wearer(welcomed + w.saves.associate { it.name to it.value })
        assertEquals(w.scene, next.scene)
        repeat(20) { w.hub(Do("down")) }
        assertEquals(before.texts.map { it.y + 48 }, w.scene.texts.map { it.y })
    }

    @Test
    fun `text size and light can be said too`() {
        val w = Wearer()
        w.hub(Do("bigger"))
        assertEquals(LensEffect.Save("captionSize", "52"), w.saves.last())
        w.hub(Do("brighter"))
        assertEquals(12 / 15f, w.brightness.last())
        w.hub(Do("darker"))
        assertEquals(10 / 15f, w.brightness.last())
    }

    @Test
    fun `at every height the picture stays on the display`() {
        for (height in 1..HIGHEST_PLACE) for (texts in listOf(Wearer(welcomed + ("height" to "$height")).apply { starts() }.scene.texts)) {
            assertTrue("$height", texts.all { it.y - it.size > 0 && it.y + 10 < Scene.HEIGHT })
        }
    }
}
