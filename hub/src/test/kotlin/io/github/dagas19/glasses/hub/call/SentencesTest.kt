package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentencesTest {
    private val sentences = Sentences()

    private fun word(text: String, final: Boolean = true, kind: WordKind = WordKind.AS_IS, mark: String = "1") =
        Word(text, null, null, mark, final, kind, "en")

    private fun add(vararg words: Word) = sentences.add(words.toList()).map { it.text }

    @Test
    fun `parts of words become sentences, and translations are left out`() {
        assertEquals(emptyList<String>(), add(word("Nov"), word("a,"), word(" ano", kind = WordKind.ORIGINAL)))
        assertEquals(
            listOf("Nova, ano oras na?"),
            add(word(" oras na?", kind = WordKind.ORIGINAL), word("what time is it?", kind = WordKind.TRANSLATION)),
        )
        assertEquals("", sentences.rest)
    }

    @Test
    fun `words that can still change are replaced and never end a sentence`() {
        assertEquals(emptyList<String>(), add(word("Nova,"), word(" what dime.", final = false)))
        assertEquals("Nova, what dime.", sentences.rest)
        assertTrue(sentences.canChange)
        assertEquals(emptyList<String>(), add(word(" what"), word(" time", final = false)))
        assertEquals("Nova, what time", sentences.rest)
        add(word(" time"))
        assertFalse(sentences.canChange)
        assertEquals("Nova, what time", sentences.end().text)
        assertEquals("", sentences.rest)
    }

    @Test
    fun `every sentence end counts, also two at once`() {
        assertEquals(listOf("One.", "Two!", "Three…", "“Four?”"), add(word("One. Two! Three… “Four?” Five")))
        assertEquals(" Five", sentences.rest)
    }

    @Test
    fun `a full stop inside a number or in p m is no end`() {
        assertEquals(emptyList<String>(), add(word("Nova, what is 2"), word(".")))
        assertEquals(emptyList<String>(), add(word("5 plus 5 p.m.")))
        assertEquals(emptyList<String>(), add(word(" in Oslo")))
        assertEquals(listOf("Nova, what is 2.5 plus 5 p.m. in Oslo?"), add(word("?")))
        assertEquals(listOf("It is 7."), add(word(" It is 7."), word(" And")))
    }

    @Test
    fun `a word that the engine gives to two speakers stays one word`() {
        val pieces = listOf("Nov" to "1", "a," to "2", " trans" to "2", "lat" to "1", "e." to "2")
        assertEquals(listOf("Nova, translate."), add(*pieces.map { (text, mark) -> word(text, mark = mark) }.toTypedArray()))
    }

    @Test
    fun `the first word of the next speaker does not stick to the word before`() {
        assertEquals(emptyList<String>(), add(word("Really", mark = "1"), word("Nova", final = false, mark = "2")))
        assertEquals("Really Nova", sentences.rest)
        assertEquals(listOf("Really."), add(word("."), word("Nova", mark = "2"), word(",", mark = "2")))
        assertEquals(" Nova,", sentences.rest)
    }

    @Test
    fun `a sentence knows who began it and who ended it`() {
        val first = sentences.add(listOf(word("Nova, think", mark = "1"), word(" hard.", mark = "2"), word(" Plan", mark = "3")))
        assertEquals(listOf(Sentence("Nova, think hard.", "1", "2")), first)
        assertEquals("3", sentences.restBy)
        sentences.clear()
        sentences.add(listOf(word("Plan", final = false, mark = "2")))
        assertEquals("2", sentences.restBy)
    }
}
