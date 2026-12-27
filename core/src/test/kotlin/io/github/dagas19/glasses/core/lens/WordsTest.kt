package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.fake.fixedWidths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SIZE = 20f
private const val TEN_LETTERS = 100f

class WordsTest {
    private fun rows(text: String) = fixedWidths.wrap(text, SIZE, TEN_LETTERS)

    @Test
    fun `rows break between words`() {
        assertEquals(listOf("one two", "three four", "five"), rows("one two three four five"))
    }

    @Test
    fun `a word that is too long is cut with a hyphen, and nothing gets lost`() {
        assertEquals(listOf("a", "nebeprisi-", "kiškiakop-", "ūsteliauti", "b"), rows("a nebeprisikiškiakopūsteliauti b"))
    }

    @Test
    fun `a long word is cut at its own hyphen`() {
        assertEquals(listOf("nakaka-", "pagpabag-", "abag"), rows("nakaka-pagpabag-abag"))
    }

    @Test
    fun `a letter keeps its marks when a word is cut`() {
        val rows = rows("x\u0301".repeat(12))
        assertTrue(rows.size > 1)
        assertTrue(rows.none { it.startsWith("\u0301") })
    }

    @Test(timeout = 2_000)
    fun `a word of thousands of letters does not stop the picture`() {
        val word = "x".repeat(20_000)
        assertEquals(word, rows(word).joinToString("") { it.removeSuffix("-") })
        assertEquals("xxxxxxxxx…", fixedWidths.fit(word, SIZE, TEN_LETTERS))
    }

    @Test
    fun `runs flow one after the other and know their place`() {
        val rows = fixedWidths.wrap(listOf("one", "two three"), SIZE, TEN_LETTERS)
        assertEquals(listOf(listOf(Piece(0, 0f, "one"), Piece(1, 40f, "two")), listOf(Piece(1, 0f, "three"))), rows)
    }

    @Test
    fun `letters of Lithuanian, Norwegian and Tagalog survive and the font has them`() {
        val all = "ąčęėįšųūž ĄČĘĖĮŠŲŪŽ æøå ÆØÅ éèêóòôü ñ Ñ áàâíìîúùû „labas“ – « » … €"
        assertEquals(all, clean(all))
        assertEquals("", all.filterNot { shown("$it") })
        assertEquals("ė", clean("e\u0307"))
    }

    @Test
    fun `text from outside brings nothing invisible with it`() {
        assertEquals("ab c d", clean(" a\u200B\u202Eb\u0007\u00A0c\td\n"))
    }

    @Test
    fun `what does not fit on one row ends with a sign`() {
        assertEquals("one two t…", fixedWidths.fit("one two three", SIZE, TEN_LETTERS))
        assertEquals("one two", fixedWidths.fit("one two", SIZE, TEN_LETTERS))
    }
}
