package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind

/** A run of words of one speaker, and the translation that follows it. */
internal class Phrase(val mark: String?, val kind: WordKind, val from: Long) {
    var to = from
        private set
    var src = ""
        private set
    var dst = ""

    /** From and to of each word. They vote on the place, because a translation has no times. */
    val times = mutableListOf<Pair<Long, Long>>()

    val read get() = if (kind == WordKind.AS_IS) src else dst

    fun add(w: Word) {
        src += w.text
        to = maxOf(to, w.toMs ?: to)
        if (w.fromMs != null && w.toMs != null && w.text.any(Char::isLetterOrDigit)) times += w.fromMs to w.toMs
    }

    private val ended get() = src.trimEnd().lastOrNull() in SENTENCE_ENDS

    fun takes(w: Word): Boolean = w.mark == mark && w.kind == kind && when (kind) {
        WordKind.AS_IS -> mayGoOn(w.fromMs ?: to)
        else -> dst.isEmpty()
    }

    fun mayGoOn(at: Long) = !ended && at - to < PAUSE_MS

    /** Both are parts of one sentence. */
    fun goesOnIn(next: Phrase) = next.mark == mark && mayGoOn(next.from)

    private companion object {
        val SENTENCE_ENDS = setOf('.', '?', '!', '…', '。', '？', '！')
    }
}

/** Adds an original word to the last phrase, or starts a new one. [now] is its time when the engine gives none. */
internal fun MutableList<Phrase>.addWord(w: Word, now: Long) {
    val phrase = lastOrNull()?.takeIf { it.takes(w) } ?: Phrase(w.mark, w.kind, w.fromMs ?: now).also { add(it) }
    phrase.add(w)
}

/** So long without a word is a pause. */
internal const val PAUSE_MS = 700L
