package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind

/** Joins the words that were really spoken into sentences. */
internal class Sentences {
    private var sure = ""
    private var unsure = ""
    private var mark: String? = null

    /** What was said since the last sentence ended. */
    val rest get() = sure + unsure
    val canChange get() = unsure.isNotEmpty()

    /** Returns the sentences that are complete now. */
    fun add(words: List<Word>): List<String> {
        val (final, open) = words.filter { it.kind != WordKind.TRANSLATION }.partition { it.final }
        final.forEach { sure += textAfter(sure, it) }
        val before = mark
        unsure = open.fold("") { text, word -> text + textAfter(sure + text, word) }
        mark = before

        val ended = mutableListOf<String>()
        while (true) {
            val end = END.find(rest)?.range?.last?.plus(1) ?: break
            if (end > sure.length) break
            ended += sure.take(end).trim()
            sure = sure.drop(end)
        }
        return ended
    }

    /** Ends the sentence without a full stop. What could still change is left out. */
    fun end(): String = sure.trim().also { clear() }

    fun clear() {
        sure = ""
        unsure = ""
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
