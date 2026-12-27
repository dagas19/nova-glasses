package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Person
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Who
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkLinesTest {
    private val lines = TalkLines()
    private val out = mutableListOf<ToGlasses>()

    private val last get() = out.lastLines()
    private val people get() = out.filterIsInstance<Who>().last().people

    private fun original(text: String, from: Long, mark: String?, final: Boolean = true, kind: WordKind = WordKind.ORIGINAL) =
        text.split(" ").mapIndexed { i, word -> Word(" $word", from + i * 200, from + i * 200 + 60, mark, final, kind, "tl") }

    private fun translation(text: String, mark: String?) =
        listOf(Word(" $text", null, null, mark, true, WordKind.TRANSLATION, "en"))

    private fun hear(vararg words: List<Word>) {
        lines.words(EngineEvent.Words(words.asList().flatten()))
        out += lines.take()
    }

    /** Three words from [from] on, and their translation. */
    private fun phrase(dst: String, from: Long, mark: String?) = hear(original("isa dalawa tatlo", from, mark), translation(dst, mark))

    private fun places(from: Long, to: Long, now: Int?, share: Map<Int, Float>) {
        for (at in from until to step 100) lines.place(Place(at, 100, now, share, own = false))
        out += lines.take()
    }

    private fun from(place: Int, from: Long, to: Long = from + 700) = places(from, to, place, mapOf(place to 0.5f))

    private fun whoSaid(dst: String) = last.single { dst in it.dst }.who

    @Test
    fun `empty words do no harm`() {
        hear(listOf(Word("", 0, 0, "1", true, WordKind.ORIGINAL, "tl"), Word("", null, null, "1", true, WordKind.TRANSLATION, "en")))
        phrase("One.", 0, "1")
        assertEquals(listOf("One."), last.map { it.dst })
    }

    @Test
    fun `rule 1, a clear direction wins over the mark`() {
        from(1, 0)
        phrase("One.", 0, "1")
        from(2, 1000)
        phrase("Two.", 1000, "1")
        assertEquals(listOf(1, 2), last.map { it.who })
    }

    @Test
    fun `rule 2, the mark breaks a tie between two places`() {
        from(1, 0)
        phrase("One.", 0, "1")
        from(2, 1000)
        phrase("Two.", 1000, "2")
        places(2000, 2700, 1, mapOf(1 to 0.31f, 2 to 0.3f))
        phrase("Three.", 2000, "2")
        assertEquals(2, whoSaid("Three."))
    }

    @Test
    fun `rule 3, a new place is the next letter, before its words`() {
        from(7, 0)
        assertEquals(listOf(Person(1, "A", 7, true)), people)
        from(3, 1000)
        assertEquals(listOf(Person(1, "A", 7, true), Person(2, "B", 3, true)), people)
        assertTrue(last.isEmpty())
    }

    @Test
    fun `rule 4, the same place with a new mark is the same person`() {
        from(1, 0, 3000)
        phrase("One.", 0, "1")
        phrase("Two.", 700, "1")
        phrase("Three.", 1400, "9")
        phrase("Four.", 2100, "9")
        assertEquals("One. Two. Three. Four.", last.single().dst)
    }

    @Test
    fun `rule 5, a mark at the place of somebody else for two phrases is nobody's name`() {
        from(1, 0, 1400)
        phrase("One.", 0, "1")
        phrase("Two.", 700, "1")
        from(2, 2400, 3800)
        phrase("Three.", 2400, "2")
        phrase("Four.", 3100, "2")
        from(1, 4800, 6900)
        phrase("Five.", 4800, "2")
        assertEquals(1, whoSaid("Five."))
        phrase("Six.", 5500, "2")
        assertNull(whoSaid("Six."))
        assertEquals(listOf(false, true), people.map { it.sure })
        phrase("Seven.", 6200, "1")
        assertEquals(1, whoSaid("Seven."))
        assertTrue(people.all { it.sure })
    }

    @Test
    fun `no places at all, the marks alone tell people apart`() {
        phrase("One.", 0, "1")
        phrase("Two.", 800, "2")
        phrase("Three.", 1600, "1")
        assertEquals(listOf(1, 2, 1), last.map { it.who })
        assertEquals(listOf(Person(1, "A", null, true), Person(2, "B", null, true)), people)
        from(4, 2400)
        phrase("Four.", 2400, "2")
        assertEquals(Person(2, "B", 4, true), people[1])
    }

    @Test
    fun `a new engine stream counts its marks from 1 again, places keep the names`() {
        from(1, 0, 1400)
        phrase("One.", 0, "1:1")
        phrase("Two.", 700, "1:1")
        from(2, 2400, 3800)
        phrase("Three.", 2400, "1:2")
        phrase("Four.", 3100, "1:2")
        from(2, 200_000, 201_400)
        phrase("Five.", 200_000, "2:1")
        phrase("Six.", 200_700, "2:1")
        from(1, 202_400, 203_800)
        phrase("Seven.", 202_400, "2:1")
        phrase("Eight.", 203_100, "2:1")
        assertEquals(listOf(1, 2, 2, 1), last.map { it.who })
        assertEquals(2, people.size)
        assertTrue(people.all { it.sure })
    }

    @Test
    fun `a new engine stream without places gives new letters`() {
        phrase("One.", 0, "1:1")
        phrase("Two.", 200_000, "2:1")
        assertEquals(listOf(1, 2), last.map { it.who })
    }

    @Test
    fun `a short place message counts less than a long one`() {
        lines.place(Place(0, 20, 1, mapOf(1 to 0.9f), own = false))
        lines.place(Place(20, 100, 2, mapOf(1 to 0.1f, 2 to 0.5f), own = false))
        hear(original("oo", 0, "1"), translation("Yes.", "1"))
        assertEquals(2, last.single().who)
    }

    @Test
    fun `the last words come after the talk was stopped`() {
        from(1, 0, 600)
        phrase("One.", 0, "1")
        assertEquals("One.", last.single().dst)
        from(1, 1000, 1200)
        places(1200, 1300, null, emptyMap())
        phrase("Two.", 1000, "1")
        assertEquals("One. Two.", last.single().dst)
    }

    @Test
    fun `not sure is nobody, and the name comes later, once`() {
        places(0, 700, 1, mapOf(1 to 0.3f, 2 to 0.29f))
        phrase("One.", 0, "2")
        assertNull(whoSaid("One."))
        from(2, 1500)
        phrase("Two.", 1500, "2")
        assertEquals(whoSaid("Two."), whoSaid("One."))
        assertEquals(1, out.filterIsInstance<Line>().filter { it.id == 1 && it.dst.isNotEmpty() }.zipWithNext().count { (a, b) -> a.who != b.who })
    }

    @Test
    fun `without mark and place nobody is named`() {
        phrase("One.", 0, null)
        assertNull(last.single().who)
    }

    @Test
    fun `the guess shows at once and may change, the translation takes its place`() {
        from(1, 0)
        hear(original("kung may", 0, "1", final = false))
        hear(original("kung mesa pa", 0, "1", final = false))
        hear(original("kung mesa pa", 0, "1"))
        hear(translation("If there is a table", "1"))
        hear(translation("left.", "1"))
        val shown = out.filterIsInstance<Line>()
        assertEquals(listOf("kung may", "kung mesa pa", "", ""), shown.map { it.src })
        assertEquals(listOf("", "", "If there is a table", "If there is a table left."), shown.map { it.dst })
        assertEquals(setOf(1), shown.map { it.id }.toSet())
    }

    @Test
    fun `a sentence in the language to read gets no line`() {
        hear(original("That is fine.", 0, "1", final = false, kind = WordKind.AS_IS))
        hear(original("That is fine. No, wait.", 0, "1", kind = WordKind.AS_IS), original("Why is that", 1000, "2", kind = WordKind.AS_IS))
        hear(original("isa dalawa.", 3000, "2"), translation("One.", "2"))
        hear(original("Fine.", 3400, "2", kind = WordKind.AS_IS))
        phrase("Two.", 5000, "1")
        assertEquals(listOf("One.", "Two."), last.map { it.dst })
    }

    @Test
    fun `its words inside a sentence of another language stay`() {
        phrase("I go to the", 0, "1")
        listOf(" meet", "ing", " room").forEachIndexed { i, piece ->
            hear(listOf(Word(piece, 600L + i * 60, 650L + i * 60, "1", true, WordKind.AS_IS, "en")))
        }
        phrase("tomorrow.", 800, "1")
        hear(original("Meeting", 5000, "1", kind = WordKind.AS_IS))
        assertEquals(listOf("I go to the meeting room tomorrow."), last.map { it.dst })
        hear(original("isa dalawa tatlo apat lima anim", 5200, "1", final = false))
        phrase("is at nine.", 5200, "1")
        assertEquals(listOf("I go to the meeting room tomorrow.", "Meeting is at nine."), last.map { it.dst })
    }

    @Test
    fun `short answers of one person stay on one line, longer text ends at a pause`() {
        from(1, 0, 9000)
        phrase("Yes.", 0, "1")
        phrase("Fine.", 2500, "1")
        phrase("We should be there a bit earlier.", 3200, "1")
        phrase("Or not.", 5500, "1")
        assertEquals(listOf("Yes. Fine. We should be there a bit earlier.", "Or not."), last.map { it.dst })
        assertEquals(listOf(false, true), last.map { it.open })
    }

    @Test
    fun `a line that is full ends`() {
        from(1, 0, 9000)
        for (i in 0 until 6) phrase("This has twenty-five here.", i * 700L, "1")
        assertEquals(2, last.size)
        assertTrue(last.all { it.dst.length <= 90 })
    }

    @Test
    fun `two people at the same time have two open lines`() {
        from(1, 0)
        phrase("I was just about", 0, "1")
        from(2, 500, 900)
        hear(original("oo", 600, "2"), translation("Yes.", "2"))
        assertEquals(listOf(true, true), last.map { it.open })
        from(1, 900, 1600)
        phrase("to call them.", 900, "1")
        assertEquals(listOf("I was just about to call them.", "Yes."), last.map { it.dst })
        from(2, 2500)
        phrase("Good.", 2500, "2")
        assertEquals(listOf(false, false, true), last.map { it.open })
    }

    @Test
    fun `a new talk knows nobody and counts its lines on`() {
        from(1, 90_000)
        phrase("One.", 90_000, "1")
        hear(original("kung may", 91_000, "1", final = false))
        val before = last.maxOf { it.id }
        lines.newTalk()
        out.clear()
        from(2, 0)
        phrase("Two.", 0, "1")
        assertEquals(listOf("Two." to 1), last.map { it.dst to it.who })
        assertEquals(before + 1, last.single().id)
        assertEquals(listOf(Person(1, "A", 2, true)), people)
    }

    @Test
    fun `words before places and places before words give the same lines`() {
        from(1, 0)
        phrase("One.", 0, "1")
        val before = TalkLinesTest().apply {
            from(1, 0)
            phrase("One.", 0, "1")
            from(2, 1000)
            from(3, 2000)
            phrase("Two.", 1000, "1")
            phrase("Three.", 2000, "1")
        }
        phrase("Two.", 1000, "1")
        phrase("Three.", 2000, "1")
        assertEquals(listOf("One."), last.map { it.dst })
        from(2, 1000)
        from(3, 2000)
        assertEquals(before.last, last)
        assertEquals(listOf(1, 2, 3), last.map { it.who })
    }
}
