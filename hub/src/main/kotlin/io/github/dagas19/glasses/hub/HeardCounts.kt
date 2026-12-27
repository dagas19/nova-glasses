package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Tells in the log how much sound and how many words came from one lens, so that one can see why a language is missed.
 * Never a word itself. One line for each [EVERY_MS] in which something came.
 */
internal class HeardCounts(
    private val id: String,
    private val after: (ms: Long, work: () -> Unit) -> Unit,
    private val log: (String) -> Unit,
) {
    private var samples = 0L
    private var squares = 0.0
    private var peak = 0
    private val words = LinkedHashMap<Pair<String, WordKind>, Int>()
    private var last: Word? = null
    private var counting = false

    fun sound(pcm: ShortArray) = synchronized(this) {
        samples += pcm.size
        for (sample in pcm) {
            squares += sample.toDouble() * sample
            peak = maxOf(peak, abs(sample.toInt()))
        }
        tellLater()
    }

    fun words(e: EngineEvent.Words) = synchronized(this) {
        val final = e.words.filter { it.final }
        for (word in final) {
            words.merge((word.lang ?: "?") to word.kind, wordsIn(word), Int::plus)
            last = word
        }
        if (final.isNotEmpty()) tellLater()
    }

    /** The engine also gives parts of words. A part that goes on with the word before has no space in front. */
    private fun wordsIn(word: Word): Int {
        val before = last?.takeIf { it.kind == word.kind && it.lang == word.lang && it.mark == word.mark }
        val parts = word.text.split(SPACES)
        return parts.drop(if (before == null) 0 else 1).count { it.any(Char::isLetterOrDigit) }
    }

    private fun tellLater() {
        if (counting) return
        counting = true
        after(EVERY_MS) { log(line()) }
    }

    private fun line() = synchronized(this) {
        val seconds = "%.1f".format(Locale.ROOT, samples / SAMPLES_PER_S)
        val average = decibel(if (samples == 0L) 0.0 else sqrt(squares / samples))
        val byLanguage = words.entries.groupBy({ it.key.first }) { "${it.value} ${nameOf(it.key.second)}" }
            .map { (lang, counts) -> "$lang ${counts.joinToString(" + ")}" }
        counting = false
        val sound = "$id: heard $seconds s, $average dB, peak ${decibel(peak.toDouble())} dB"
        samples = 0
        squares = 0.0
        peak = 0
        words.clear()
        "$sound; ${byLanguage.joinToString().ifEmpty { "no words" }}"
    }

    companion object {
        const val EVERY_MS = 10_000L
        private const val SAMPLES_PER_S = 16_000.0
        private val SPACES = Regex("\\s+")

        /** Of full scale. Digital silence is -99. */
        private fun decibel(level: Double) = maxOf(20 * log10(level / 32_768), -99.0).roundToInt()

        private fun nameOf(kind: WordKind) = when (kind) {
            WordKind.ORIGINAL -> "original"
            WordKind.TRANSLATION -> "translation"
            WordKind.AS_IS -> "as it is"
        }
    }
}
