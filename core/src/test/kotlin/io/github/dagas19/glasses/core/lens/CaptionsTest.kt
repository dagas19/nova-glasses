package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Person
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.Trouble
import io.github.dagas19.glasses.core.wire.Who
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionsTest {
    private val said = listOf(
        Said(1, "Kumusta kayo", "How are you all today?", -50f),
        Said(2, "Mabuti naman kami", "We are fine, thank you for asking.", 40f),
        Said(3, "Er det ledig bord her inne", "Is there a free table in here for the three of us?", 175f),
        Said(3, "Vi er sultne", "We are hungry.", 175f),
        Said(1, "Sandali lang po", "One moment, please.", -50f),
        Said(2, "Ar galime sėdėti prie lango", "Can we sit at the window, where it is not so loud?", 40f),
        Said(1, "Oo naman", "Of course.", -50f),
        Said(3, "Takk", "Thank you.", 175f),
    )

    private class Said(val who: Int, val src: String, val dst: String, val turn: Float)

    /** Each one speaks, his words come in parts, and the next one begins. */
    private fun talk(times: Int = 3) = Wearer().apply {
        starts()
        people("A", "B", "C")
        var id = 0
        repeat(times) {
            for (s in said) {
                id++
                val words = s.dst.split(' ')
                hears(s.who, s.turn)
                after(300)
                line(id, s.who, s.src, "")
                for (n in words.indices) {
                    after(130)
                    hears(s.who, s.turn)
                    line(id, s.who, s.src, words.take(n + 1).joinToString(" "))
                }
                after(200)
                line(id, s.who, "", s.dst, open = false)
                hears(null)
                after(400)
            }
        }
        after(500)
    }

    @Test
    fun `no finished line moves except up, by whole rows, or changes`() {
        val scenes = talk(5).scenes.map { it.second }
        val finished = said.map { it.dst }.toSet()
        var moves = 0
        for ((a, b) in scenes.zipWithNext()) {
            // A text with more than one place may be said twice; only rows of one kind are followed.
            val before = a.texts.filter { it.size == CaptionSize.NORMAL.size && it.text in finished }.groupBy { it.text }
            for ((text, places) in before) {
                val old = places.singleOrNull() ?: continue
                val new = b.texts.singleOrNull { it.text == text && it.size == CaptionSize.NORMAL.size } ?: continue
                assertEquals(text, old.x, new.x)
                val up = old.y - new.y
                if (up != 0f) moves++
                assertTrue("$text moved by $up", up >= 0 && up % CaptionSize.NORMAL.step == 0f)
            }
        }
        assertTrue("$moves moves were followed", moves > 10)
    }

    @Test
    fun `three finished rows stay above the living line`() {
        val w = talk(1).apply { hears(1, -50f); after(100); line(50, 1, "Tara na", "Let us"); after(200) }
        val living = w.scene.texts.first { it.text == "Let us" }
        assertEquals(1f, living.light)
        assertEquals(3, w.scene.texts.filter { it.size == CaptionSize.NORMAL.size && it.y < living.y }.map { it.y }.distinct().size)
        val original = w.scene.texts.first { it.text == "Tara na" }
        assertEquals(living.y, original.y)
        assertTrue(original.light < 0.7f)
    }

    @Test
    fun `the arrow shows the side of the one who talks now, and nothing for front`() {
        fun arrow(turn: Float?): List<Scene.Point>? {
            val w = threePeople().apply { hears(3, 0f); after(150); hears(3, turn); after(150) }
            return w.scene.strokes.singleOrNull { it.points.size == 3 }?.points
        }
        val left = checkNotNull(arrow(-60f))
        assertTrue(left[1].x < left[0].x)
        val right = checkNotNull(arrow(60f))
        assertTrue(right[1].x > right[0].x)
        val behind = checkNotNull(arrow(-170f))
        assertTrue(behind[1].y > behind[0].y)
        assertEquals(null, arrow(5f))
        assertEquals(null, arrow(null))
    }

    @Test
    fun `the arrow goes when nobody speaks any more`() {
        val w = threePeople()
        assertTrue(w.scene.strokes.any { it.points.size == 3 })
        w.hears(null)
        w.after(900)
        assertFalse(w.scene.strokes.any { it.points.size == 3 })
    }

    @Test
    fun `a new voice gets its place and name before its words`() {
        val w = threePeople().apply { line(3, 3, "", "I can drive. Who else needs a ride?", open = false); after(200) }
        fun ride() = w.scene.texts.single { it.text.endsWith("ride?") }.y
        assertEquals(448f, ride())
        w.hears(1, -60f)
        w.after(100)
        assertEquals(448f - CaptionSize.NORMAL.step, ride())
        assertEquals(448f, w.scene.texts.last { it.text == "A" }.y)
        w.line(4, 1, "Tara", "Good.")
        w.after(100)
        assertEquals(448f - CaptionSize.NORMAL.step, ride())
        assertEquals(448f, w.scene.texts.single { it.text == "Good." }.y)
    }

    @Test
    fun `the same person goes on without a second name`() {
        val w = Wearer().apply {
            starts(); people("A", "B")
            line(1, 1, "", "Yes.", open = false); after(200)
            line(2, 1, "", "Fine.", open = false); after(200)
            line(3, 1, "", "And there is one more thing to say.", open = false); after(200)
        }
        assertEquals(1, w.scene.texts.count { it.text == "A" })
        assertTrue(w.words, w.words.replace(" | ", " ").contains("Yes. Fine. And there is"))
    }

    @Test
    fun `unsure is a question mark, and a name that comes later changes no words`() {
        val w = Wearer().apply { starts(); people("A"); line(1, null, "", "Who is there?"); after(200) }
        val words = w.scene.texts.single { it.text == "Who is there?" }
        assertTrue(w.scene.texts.any { it.text == "?" })
        w.line(1, 1, "", "Who is there?")
        w.after(200)
        assertFalse(w.scene.texts.any { it.text == "?" })
        assertEquals(words, w.scene.texts.single { it.text == "Who is there?" })
    }

    @Test
    fun `no letter while nobody knows who it is and there is no translation yet`() {
        val w = Wearer().apply { starts(); people("A"); line(1, null, "Sino yan", ""); after(200) }
        assertEquals(listOf("Sino yan"), w.scene.texts.filter { it.y > Look.TOP && it.y <= 448f }.map { it.text })
        w.line(1, null, "yan", "Who is")
        w.after(200)
        assertTrue(w.words, w.scene.texts.any { it.text == "?" })
    }

    @Test
    fun `a finished line can still learn who said it, and nothing moves`() {
        val w = threePeople().apply { line(4, null, "", "I have room.", open = false); after(200) }
        val words = w.scene.texts.filter { it.size == CaptionSize.NORMAL.size }
        assertTrue(w.words, w.scene.texts.any { it.text == "?" })
        w.after(2_000)
        w.line(4, 1, "", "I have room.", open = false)
        w.after(200)
        assertFalse(w.words, w.scene.texts.any { it.text == "?" })
        assertEquals(448f, w.scene.texts.last { it.text == "A" }.y)
        assertEquals(words, w.scene.texts.filter { it.size == CaptionSize.NORMAL.size })
    }

    @Test
    fun `a line without words takes no space and stands between nobody`() {
        fun talk(emptyLine: Boolean) = Wearer().apply {
            starts(); people("A", "B")
            line(1, 1, "", "Yes.", open = false); after(200)
            if (emptyLine) line(2, 2, "", "")
            after(200)
            line(3, 1, "", "Fine."); after(200)
        }
        assertEquals(talk(false).scene, talk(true).scene)
        val alone = Wearer().apply { starts(); line(1, null, "", ""); after(10_100) }
        assertTrue(alone.words, alone.scene.has("I hear nobody."))
    }

    @Test
    fun `words that move to another line are gone from the first one`() {
        val w = threePeople().apply { line(3, 3, "", ""); line(4, 2, "", "I can drive. Who else"); after(200) }
        assertEquals(1, w.scene.texts.count { it.text.startsWith("I can drive") })
        assertEquals(1, w.scene.texts.count { it.text == "B" })
    }

    @Test
    fun `lost sound is one mark, however often it happens`() {
        val w = threePeople().apply { repeat(3) { loseSound(); after(200) } }
        assertEquals(3, w.scene.strokes.count { it.points.size == 2 && it.width == 4f })
    }

    @Test
    fun `when it goes too fast the number of missed lines shows, and goes again`() {
        val w = threePeople()
        repeat(6) {
            w.line(10 + it, it % 2 + 1, "", "This is a line nobody can read in time, number $it.", open = false)
            w.after(150)
        }
        w.line(30, 3, "sandali", "")
        w.after(150)
        val missed = w.scene.texts.single { it.text.startsWith("+") }
        assertTrue(missed.text, missed.text.drop(1).toInt() >= 2)
        w.after(10_000)
        assertFalse(w.scene.has("+"))
    }

    @Test
    fun `older lines stand still while new ones come, and the way back is by itself`() {
        val w = talk().apply { does(Move.BACK) }
        val words = w.scene.texts.filter { it.size == CaptionSize.NORMAL.size }
        w.line(90, 1, "", "Something new.", open = false)
        w.after(200)
        assertEquals(words, w.scene.texts.filter { it.size == CaptionSize.NORMAL.size })
        assertTrue(w.words, w.scene.has("newer"))
        w.after(20_000)
        assertTrue(w.words, w.scene.has("Something new."))
    }

    @Test
    fun `no row is skipped on the way to the older ones, in any size`() {
        for (size in CaptionSize.entries) {
            val w = threePeople(size)
            repeat(20) { w.line(10 + it, it % 2 + 1, "", "Line $it.", open = false); w.after(3_000) }
            val seen = mutableSetOf<String>()
            fun look() = w.scene.texts.filter { it.text.startsWith("Line") }.forEach { seen += it.text }
            look()
            repeat(25) { w.does(Move.BACK); look() }
            assertEquals("$size", 20, seen.size)
        }
    }

    @Test
    fun `the engine's trouble shows until the next words, and a quiet engine is no fault`() {
        val w = threePeople().apply { hub(Trouble("engine_down", "The translator does not answer.")) }
        assertTrue(w.words, w.scene.has("No translation now."))
        w.line(4, 1, "", "Hello again.")
        w.after(200)
        assertFalse(w.words, w.scene.has("No translation now."))
        w.hub(Trouble("engine_quiet", "Nobody has spoken for 2 minutes."))
        assertTrue(w.words, w.scene.has("Waiting") && w.scene.has("Hello again.") && w.microphoneOpen)
        w.people("A", "B", "C")
        assertTrue(w.words, w.scene.has("Translating"))
    }

    @Test
    fun `every new connection asks the hub to listen again, and a short break shows nothing`() {
        val w = threePeople()
        val scene = w.scene
        w.link(Link.SEARCHING)
        w.after(1_000)
        w.link(Link.CONNECTED)
        assertEquals(scene, w.scene)
        assertEquals(2, w.listens.count { it.on && it.captions })
        w.link(Link.SEARCHING)
        w.after(31_000)
        assertTrue(w.words, w.scene.has("No connection."))
        w.link(Link.CONNECTED)
        assertEquals(3, w.listens.count { it.on && it.captions })
        w.does(Move.TAP)
        w.link(Link.SEARCHING)
        assertEquals(Listen(on = false), w.sent.last())
        w.link(Link.CONNECTED)
        assertEquals(3, w.listens.count { it.on && it.captions })
    }

    @Test
    fun `after a new connection translated words stay, and new lines with old numbers are new`() {
        val w = threePeople().apply { hub(Sync(emptyList(), emptyList(), emptyList())); after(200) }
        assertTrue(w.words, w.scene.has("water.") && w.scene.texts.any { it.text == "B" })
        assertTrue(w.words, w.scene.has("I can drive.") && !w.scene.has("sinong"))
        w.hub(Sync(listOf(Person(1, "A", 1, true)), listOf(Line(1, 1, "", "A new start.", w.now, false)), emptyList()))
        w.after(200)
        assertTrue(w.words, w.scene.has("I can drive.") && w.scene.has("A new start."))
    }

    @Test
    fun `after a pause a new talk begins below the old one, and both keep their names`() {
        val w = Wearer().apply { starts(); people("A", "B") }
        w.line(1, 1, "", "One.", open = false)
        w.line(2, 2, "", "Two.")
        w.after(200)
        w.does(Move.TAP, Move.TAP)
        w.hub(Who(listOf(Person(1, "A", 1, sure = true))))
        w.line(3, 2, "", "Three.")
        w.after(200)
        val rows = w.scene.texts.filter { it.size == CaptionSize.NORMAL.size }.sortedBy { it.y }
        assertEquals(listOf("One.", "Two.", "Three."), rows.map { it.text })
        assertEquals(listOf("A", "B", "?"), rows.map { row -> w.scene.texts.single { it.y == row.y && it.x < row.x }.text })
    }

    @Test
    fun `a talk can go on for hours`() {
        val w = talk(60)
        assertTrue(w.scene.texts.count { it.size == CaptionSize.NORMAL.size } in 3..8)
        val y = w.scene.texts.filter { it.size == CaptionSize.NORMAL.size }.maxOf { it.y }
        assertEquals(448f, y)
    }
}
