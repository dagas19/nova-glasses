package io.github.dagas19.glasses.net.engine.replay

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineEvent.Failed
import io.github.dagas19.glasses.core.speech.EngineEvent.Finished
import io.github.dagas19.glasses.core.speech.EngineEvent.Words
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.net.engine.HandWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReplayEngineTest {
    private val setup = EngineSetup(listOf("tl"), "en")
    private val worker = HandWorker()
    private val heard = mutableListOf<EngineEvent>()

    private fun example(name: String) = File(System.getProperty("testdata"), "engine/$name.jsonl").readText()

    private fun finals(talk: List<SavedEvent>) =
        talk.mapNotNull { it.event as? Words }.flatMap { it.words }.filter { it.final }

    /** What each speaker says, turn by turn. */
    private fun turns(words: List<Word>): List<String> {
        val turns = mutableListOf<Pair<String?, String>>()
        for (word in words) {
            val last = turns.lastOrNull()
            if (last?.first == word.mark) turns[turns.lastIndex] = last?.first to last?.second + word.text else turns += word.mark to word.text
        }
        return turns.map { (mark, text) -> "$mark: $text" }
    }

    @Test
    fun `the first example reads as three friends who look for a place to eat`() {
        val talk = finals(SavedTalk.read(example("where-to-eat")))
        val english = listOf(
            "1: I'm hungry. Where are we eating?",
            "2: There's a new grill place near the beach.",
            "3: Grilled food again? We just had that yesterday.",
            "1: True. How about noodles instead?",
            "3: Sounds good to me.",
            "2: Okay, but let's hurry, they close early.",
            "1: Let's go, it's my treat!",
        )
        assertEquals(english, turns(talk.filter { it.kind != WordKind.ORIGINAL }))
        val spoken = listOf(
            "1: Gutom na ako. Saan tayo kakain?",
            "2: May bagong ihawan malapit sa dagat.",
            "3: Ihaw na naman? Kahapon lang 'yon.",
            "1: Oo nga. Paano kung pansit na lang?",
            "3: Sounds good to me.",
            "2: Sige, pero bilisan natin, maaga silang magsara.",
            "1: Tara na, ako ang magbabayad!",
        )
        assertEquals(spoken, turns(talk.filter { it.kind != WordKind.TRANSLATION }))
    }

    @Test
    fun `the second example reads as the same friends at the table`() {
        val talk = finals(SavedTalk.read(example("at-the-table")))
        val english = listOf(
            "1: What's good here?",
            "2: Try the sinigang, it's so sour!",
            "3: Adobo for me, and two rice.",
            "1: Two? I thought you were on a diet.",
            "3: The diet starts tomorrow.",
        )
        assertEquals(english, turns(talk.filter { it.kind != WordKind.ORIGINAL }))
    }

    @Test
    fun `the examples keep the rules of a real answer`() {
        for (name in listOf("where-to-eat", "at-the-table")) {
            val talk = SavedTalk.read(example(name))
            assertEquals(name, talk.map { it.atMs }.sorted(), talk.map { it.atMs })
            assertEquals(name, Finished, talk.last().event)
            var spokenUntil = 0L
            for ((at, event) in talk) {
                val words = (event as? Words)?.words ?: continue
                assertEquals("$name $at: final words first", words.sortedBy { !it.final }, words)
                for (word in words) {
                    assertEquals("$name $at ${word.text}", word.kind == WordKind.TRANSLATION, word.fromMs == null)
                    assertTrue("$name $at ${word.text}: heard before it was spoken", (word.toMs ?: 0) < at)
                }
                words.mapNotNull { it.fromMs }.forEach { assertTrue("$name $at: a final word comes again", it >= spokenUntil) }
                spokenUntil = words.filter { it.final }.mapNotNull { it.toMs }.maxOrNull() ?: spokenUntil
            }
        }
    }

    private val short = """
        {"at":100,"words":[{"text":"Oo","from":10,"to":60,"mark":"1","lang":"tl"}]}
        {"at":300,"words":[{"text":"Yes","mark":"1","final":true,"kind":"TRANSLATION","lang":"en"}]}
        {"at":300,"finished":true}
        {"at":900,"failed":"engine_busy","retry":true}
    """.trimIndent()

    private val shortEvents = listOf(
        Words(listOf(Word("Oo", 10, 60, "1", false, WordKind.ORIGINAL, "tl"))),
        Words(listOf(Word("Yes", null, null, "1", true, WordKind.TRANSLATION, "en"))),
        Finished,
        Failed("engine_busy", retry = true),
    )

    @Test
    fun `it plays in real time on the clock of the glasses`() {
        val start = worker()
        ReplayEngine(SavedTalk.read(short), worker, worker).open(setup, heard::add)

        worker.forward(99)
        assertTrue(heard.isEmpty())
        worker.forward(1)
        assertEquals(listOf(shortEvents[0].movedBy(start)), heard)
        worker.forward(200)
        assertEquals(3, heard.size)
        worker.forward(600)
        assertEquals(shortEvents.map { it.movedBy(start) }, heard)
    }

    @Test
    fun `it plays all at once when asked, and stops when closed`() {
        val start = worker()
        ReplayEngine(SavedTalk.read(short), worker, worker, realTime = false).open(setup, heard::add)
        worker.settle()
        assertEquals(shortEvents.map { it.movedBy(start) }, heard)

        heard.clear()
        ReplayEngine(SavedTalk.read(short), worker, worker).open(setup, heard::add).close()
        worker.forward(5_000)
        assertTrue(heard.isEmpty())
    }

    @Test
    fun `a row that says nothing is refused`() {
        assertThrows(IllegalArgumentException::class.java) { SavedTalk.read("""{"at":5}""") }
    }
}
