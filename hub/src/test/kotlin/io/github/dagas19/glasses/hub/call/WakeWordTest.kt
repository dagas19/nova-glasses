package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.hub.call.Heard.Calling
import io.github.dagas19.glasses.hub.call.Heard.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeWordTest {
    private val wake = WakeWord()

    private fun finished(text: String, atMs: Long = 0, by: String? = null) = wake.heard(text, finished = true, atMs, by)
    private fun unfinished(text: String, atMs: Long = 0) = wake.heard(text, finished = false, atMs)

    @Test
    fun `the name at the start of a sentence is a call, in any letters and with any punctuation`() {
        listOf(
            "Nova, what time is it?",
            "nova what time is it?",
            "NOVA! What time is it?",
            "Nova... what time is it?",
            "- Hey, Nova: what time is it?",
            "hey nova what time is it?",
            "That was good. Nova, what time is it?",
            "Really?! \"Hey Nova, what time is it?",
            "Nova. Nova, what time is it? ",
        ).forEach { text ->
            assertEquals(text, "what time is it?", (finished(text) as Request).text.replaceFirstChar(Char::lowercase))
        }
    }

    @Test
    fun `the name anywhere else is not a call`() {
        listOf(
            "The Nova Scotia trip was good.",
            "I asked Nova, what time is it?",
            "Novak won the match.",
            "Nova's answer was good.",
            "Hey, what time is it?",
            "In 2.5 Nova years",
            "",
            "...",
        ).forEach { assertNull(it, finished(it)) }
    }

    @Test
    fun `all that follows the name is the request`() {
        assertEquals(
            Request("What time is it in Tokyo? And in Oslo?"),
            finished("Nova. What time is it in Tokyo? And in Oslo?"),
        )
    }

    @Test
    fun `a sentence of the same speaker right after a request belongs to it, but not for ever`() {
        val soon = WakeWord.GOES_ON_MS
        assertEquals(Request("think hard."), finished("Nova, think hard.", 0, "1"))
        assertNull(finished("What?", 100, "2"))
        assertEquals(Calling("think hard. Plan"), wake.heard("Plan", finished = false, soon, "1"))
        assertEquals(Request("think hard. Plan my day."), finished("Plan my day.", 9_000, "1"))
        assertEquals(Request("think hard. Plan my day. It rains."), finished("It rains.", 9_000 + soon, "1"))
        assertNull(finished("Good.", 9_001 + 2 * soon, "1"))

        finished("Nova, tell me", 0, "1")
        val all = (1..30).map { finished("more.", it * 1_000L, "1") }
        assertEquals(WakeWord.LONGEST_MS / 1_000, all.count { it != null }.toLong())
    }

    @Test
    fun `an unfinished call shows what was said so far`() {
        assertEquals(Calling(""), unfinished("Nova", 100))
        assertEquals(Calling("what time"), unfinished("Nova, what time", 400))
        assertEquals(Request("what time is it?"), finished("Nova, what time is it?", 900))
        assertNull(finished("It is late.", 1_000, by = "2"))
    }

    @Test
    fun `a longer word takes the call back`() {
        assertEquals(Calling(""), unfinished("Nova"))
        assertNull(unfinished("Novak"))
        assertNull(finished("Novak won."))
    }

    @Test
    fun `after the name alone the next sentence is the request`() {
        assertEquals(Calling(""), finished("Hey Nova.", 1_000))
        assertNull(finished("...", 2_000))
        assertEquals(Calling("What time"), unfinished("What time", 9_000))
        assertEquals(Request("What time is it?"), finished("What time is it?", 12_000))
        assertNull(finished("It is late.", 12_500, by = "2"))
    }

    @Test
    fun `after the name alone nobody waits longer than 8 seconds`() {
        finished("Nova.", 1_000)
        assertNull(finished("It is late.", 9_001))
    }

    @Test
    fun `for 8 seconds after an answer one sentence needs no name`() {
        wake.answered(10_000)
        assertEquals(Request("And in Oslo?", named = false), finished("And in Oslo?", 18_000))
        assertNull(finished("Thanks.", 18_100, by = "2"))

        wake.answered(20_000)
        assertNull(finished("Let us go.", 28_001))
    }

    @Test
    fun `what began before the end of the answer is not a request`() {
        unfinished("It is", 9_500)
        wake.answered(10_000)
        assertNull(finished("It is noon.", 10_400))
        assertEquals(Request("And in Oslo?", named = false), finished("And in Oslo?", 11_000))
    }

    @Test
    fun `the name works in the time after an answer too`() {
        wake.answered(10_000)
        assertEquals(Request("and in Oslo?"), finished("Good. Nova, and in Oslo?", 11_000))
    }
}
