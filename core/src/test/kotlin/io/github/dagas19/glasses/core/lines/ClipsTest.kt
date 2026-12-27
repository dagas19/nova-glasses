package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.wire.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipsTest {
    private val clips = Clip.names.associateWith(Clip::read)

    /** "By phrase" in notes/bench/direction/join-result.txt. */
    private val bench = mapOf(
        "calm-quiet" to 100, "fast-quiet" to 100, "overlap-quiet" to 95,
        "calm-10db" to 100, "fast-10db" to 100, "overlap-10db" to 91,
    )

    /** Percent of words on the right person. A person is the voice with most words under his letter, "?" is always wrong. */
    private fun right(clip: Clip, lines: List<Line>, phrase: (Clip.Said) -> String = { it.dst }): Double {
        val said = clip.truth.map { word -> word.voice to lines.single { phrase(word) in it.dst }.who }
        val owner = said.filter { it.second != null }.groupBy({ it.second }, { it.first })
            .mapValues { (_, voices) -> voices.groupingBy { it }.eachCount().maxBy { it.value }.key }
        return said.count { (voice, who) -> owner[who] == voice } * 100.0 / said.size
    }

    @Test
    fun `as many words on the right person as in the bench`() {
        for ((name, clip) in clips) {
            val lines = clip.play().map { it.message }.lastLines()
            val percent = right(clip, lines) { it.bench }
            println("$name: right person $percent, each word in its own phrase ${right(clip, lines)}")
            assertEquals(name, bench.getValue(name).toDouble(), percent, 2.0)
        }
    }

    @Test
    fun `without places the marks alone decide`() {
        for ((name, clip) in clips) {
            val alone = Clip(clip.words, emptyList(), clip.truth)
            assertEquals(name, 72.0, right(clip, alone.play().map { it.message }.lastLines()), 1.0)
        }
    }

    @Test
    fun `every translated phrase is on one line, whole and in order`() {
        for ((name, clip) in clips) {
            val all = clip.play().map { it.message }.lastLines().joinToString(" ") { it.dst }
            val phrases = clip.truth.map { it.dst }.distinct()
            assertEquals(name, phrases.toSet(), phrases.filter { it in all }.toSet())
            assertEquals(name, phrases.sumOf { it.length + 1 }, all.length + 1)
        }
    }

    @Test
    fun `no finished word ever changes, and a finished line changes only its name, once, within 3 s`() {
        for ((name, clip) in clips) for (late in listOf(0L, 800L)) {
            val before = mutableMapOf<Int, Line>()
            val closedAt = mutableMapOf<Int, Long>()
            val renamed = mutableSetOf<Int>()
            for (out in clip.play(late)) {
                val line = out.message as? Line ?: continue
                val old = before.put(line.id, line)
                assertTrue("$name: $old then $line", line.dst.startsWith(old?.dst ?: ""))
                if (old?.open == false) {
                    assertEquals(name, old.copy(who = line.who), line)
                    assertTrue(name, renamed.add(line.id) && out.at - closedAt.getValue(line.id) <= 3000)
                }
                if (!line.open) closedAt.putIfAbsent(line.id, out.at)
            }
        }
    }

    @Test
    fun `at most ten messages a second`() {
        for ((name, clip) in clips) {
            val times = clip.play().map { it.at }
            val most = times.maxOf { start -> times.count { it in start until start + 1000 } }
            println("$name: at most $most messages in a second")
            assertTrue("$name: $most", most <= 10)
        }
    }

    /** Up to the time when the translation is here. From then on the English does not wait for the last 0.18 s of places. */
    @Test
    fun `places that come after their words give the same lines`() {
        for ((name, clip) in clips) {
            val early = clip.play(placeLateMs = -2000).map { it.message }.lastLines()
            for (late in listOf(0L, 250L, 500L)) {
                assertEquals("$name, $late ms late", early, clip.play(late).map { it.message }.lastLines())
            }
        }
    }

    @Test
    fun `the guess of the original words is there at once`() {
        for ((name, clip) in clips) {
            val firstWord = clip.words.first().at
            val first = clip.play().first { (it.message as? Line)?.src?.isNotEmpty() == true }
            assertEquals(name, firstWord, first.at)
        }
    }

    @Test
    fun `a two hour talk does not grow in memory`() {
        val clip = clips.getValue("overlap-10db")
        val length = clip.words.last().at + 1000
        val lines = TalkLines()
        var id = 0
        fun hours(from: Int, to: Int): Long {
            for (round in from until to) {
                val shift = round * length
                val words = clip.words.map { answer ->
                    Clip.Answer(answer.at + shift, answer.words.map {
                        Clip.SavedWord(it.text, it.from?.plus(shift), it.to?.plus(shift), it.mark, it.final, it.kind, it.lang)
                    })
                }
                val out = Clip(words, clip.places.map { it.copy(at = it.at + shift) }, emptyList()).play(lines = lines)
                id = out.mapNotNull { it.message as? Line }.maxOf { it.id }
            }
            repeat(3) { System.gc() }
            return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        }

        val rounds = (2 * 3600_000 / length).toInt()
        val early = hours(0, rounds / 10)
        val end = hours(rounds / 10, rounds)
        println("two hours: $id lines, ${(end - early) / 1024} KB more than after 12 minutes")
        assertTrue("$id lines", id > rounds * 10)
        assertTrue("${end - early} bytes more", end - early < 300_000)
    }
}
