package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind

/** [from] and [to] = the marks of the speakers of its first and its last letter. */
internal data class Sentence(val text: String, val from: String?, val to: String?)

/** Joins the words that were really spoken into sentences. */
internal class Sentences {
    private var sure = ""
    private var unsure = ""
    private var mark: String? = null

    /** Who spoke each letter of [sure]. */
    private val sureBy = mutableListOf<String?>()
    private var unsureBy: String? = null

    /** What was said since the last sentence ended. */
    val rest get() = sure + unsure

    /** Who began [rest]. */
    val restBy get() = sure.indexOfFirst(Char::isLetterOrDigit).let { if (it < 0) unsureBy else sureBy[it] }
    val canChange get() = unsure.isNotEmpty()

    /** Returns the sentences that are complete now. */
    fun add(words: List<Word>): List<Sentence> {
        val (final, open) = words.filter { it.kind != WordKind.TRANSLATION }.partition { it.final }
        for (word in final) {
            val text = textAfter(sure, word)
            sure += text
            repeat(text.length) { sureBy += word.mark }
        }
        val before = mark
        unsure = open.fold("") { text, word -> text + textAfter(sure + text, word) }
        mark = before
        unsureBy = open.firstOrNull { it.text.any(Char::isLetterOrDigit) }?.mark

        val ended = mutableListOf<Sentence>()
        while (true) {
            val end = END.find(rest)?.range?.last?.plus(1) ?: break
            if (end > sure.length) break
            ended += take(end)
        }
        return ended
    }

    /** Ends the sentence without a full stop. What could still change is left out. */
    fun end(): Sentence = take(sure.length).also { clear() }

    private fun take(end: Int): Sentence {
        val letters = (0 until end).filter { sure[it].isLetterOrDigit() }
        val sentence = Sentence(sure.take(end).trim(), letters.firstOrNull()?.let(sureBy::get), letters.lastOrNull()?.let(sureBy::get))
        sure = sure.drop(end)
        sureBy.subList(0, end).clear()
        return sentence
    }

    fun clear() {
        sure = ""
        sureBy.clear()
        unsure = ""
        unsureBy = null
    }

    /** The first word of another speaker comes without a space. In noise the speaker also changes inside a word: "Nov", "a". */
    private fun textAfter(before: String, word: Word): String {
        val first = word.text.firstOrNull() ?: return ""
        val sameWord = before.lastOrNull()?.isLetter() == true && first.isLowerCase()
        val glued = mark != null && word.mark != mark && !first.isWhitespace() && !sameWord
        mark = word.mark
        return if (glued) " ${word.text}" else word.text
    }

    private companion object {
        /** A full stop behind a digit or a single letter may belong to "2.5" or "p.m.", so what follows decides. */
        val END = Regex(
            """(?:[?!…]|(?<!\d|\b\p{L})\.|\.(?=["”’')\]]*\s+[^\p{Ll}\s]))[.?!…]*["”’')\]]*(?=\s|$)|[。？！]+""",
        )
    }
}
