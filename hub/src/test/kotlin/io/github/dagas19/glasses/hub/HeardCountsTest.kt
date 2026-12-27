package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.speech.WordKind.AS_IS
import io.github.dagas19.glasses.core.speech.WordKind.ORIGINAL
import io.github.dagas19.glasses.core.speech.WordKind.TRANSLATION
import io.github.dagas19.glasses.hub.fake.FakeTimer
import org.junit.Assert.assertEquals
import org.junit.Test

class HeardCountsTest {
    private val timer = FakeTimer()
    private val log = mutableListOf<String>()
    private val counts = HeardCounts("g1", timer, log::add)

    private fun word(text: String, lang: String?, kind: WordKind, final: Boolean = true) =
        Word(text, null, null, "1", final, kind, lang)

    private fun words(vararg words: Word) = counts.words(EngineEvent.Words(words.toList()))

    @Test
    fun `one line for 10 seconds, with loudness and whole words by language and kind`() {
        repeat(124) { counts.sound(ShortArray(1_280) { 328 }) }
        counts.sound(ShortArray(1_280) { -32_768 })
        words(word("Ano", "tl", ORIGINAL), word("'ng", "tl", ORIGINAL), word(" masarap", "tl", ORIGINAL))
        words(word("?", "tl", ORIGINAL), word("What's good here?", "en", TRANSLATION))
        words(word(" Oh", "en", AS_IS), word(" no", "en", AS_IS, final = false), word(" hm", null, AS_IS))
        timer.pass(9_999)
        assertEquals(emptyList<String>(), log)
        timer.pass(1)
        assertEquals(
            listOf("g1: heard 10.0 s, -21 dB, peak 0 dB; tl 2 original, en 3 translation + 1 as it is, ? 1 as it is"),
            log,
        )
    }

    @Test
    fun `sound without words is told, and silence is not`() {
        counts.sound(ShortArray(16_000) { 328 })
        timer.pass(10_000)
        assertEquals(listOf("g1: heard 1.0 s, -40 dB, peak -40 dB; no words"), log)
        words(word("Mango", "en", AS_IS, final = false))
        timer.pass(60_000)
        assertEquals(1, log.size)
    }
}
