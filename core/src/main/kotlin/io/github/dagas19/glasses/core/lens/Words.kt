package io.github.dagas19.glasses.core.lens

import java.text.BreakIterator
import java.text.Normalizer

/** Words of one run on one row. [x] counts from the left edge of the row. */
internal data class Piece(val run: Int, val x: Float, val text: String)

/** Text from outside: letters in one form, nothing invisible, no line breaks. */
internal fun clean(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC)
        .map { if (it.isWhitespace()) ' ' else it }
        .filter { !it.isISOControl() && it.category != CharCategory.FORMAT }
        .joinToString("")
        .trim()

/** Flows all [runs] one after the other into rows of at most [room], broken between words. */
internal fun FontWidths.wrap(runs: List<String>, size: Float, room: Float): List<List<Piece>> {
    val rows = mutableListOf<MutableList<Piece>>()
    runs.forEachIndexed { run, text ->
        for (word in text.split(' ').filter { it.isNotEmpty() }.flatMap { cut(it, size, room) }) {
            val last = rows.lastOrNull()?.last()
            val next = when {
                last == null -> null
                last.run == run -> last.copy(text = "${last.text} $word")
                else -> Piece(run, last.x + width("${last.text} ", size), word)
            }
            when {
                next == null || next.x + width(next.text, size) > room -> rows += mutableListOf(Piece(run, 0f, word))
                next.x == last?.x -> rows.last()[rows.last().lastIndex] = next
                else -> rows.last() += next
            }
        }
    }
    return rows
}

internal fun FontWidths.wrap(text: String, size: Float, room: Float): List<String> =
    wrap(listOf(text), size, room).map { it.single().text }

/** [text] on one row. What does not fit goes, and "…" says so. */
internal fun FontWidths.fit(text: String, size: Float, room: Float): String {
    if (width(text, size) <= room) return text
    val end = letterEnds(text).takeWhile { width(text.take(it).trimEnd() + "…", size) <= room }.lastOrNull() ?: 0
    return text.take(end).trimEnd() + "…"
}

/**
 * A word that is wider than a row: cut at its own hyphen or slash, else between two letters with a hyphen added.
 * It measures from the front: from the end a very long word would stop the picture for minutes.
 */
private fun FontWidths.cut(word: String, size: Float, room: Float): List<String> {
    val parts = mutableListOf<String>()
    var rest = word
    while (width(rest, size) > room) {
        val ends = letterEnds(rest)
        val end = ends.takeWhile { width(rest.take(it) + "-", size) <= room }.lastOrNull() ?: ends.first()
        val own = rest.take(end).indexOfLast { it == '-' || it == '/' } + 1
        if (own > end / 2) {
            parts += rest.take(own)
            rest = rest.drop(own)
        } else {
            parts += rest.take(end) + "-"
            rest = rest.drop(end)
        }
        if (rest.isEmpty()) return parts
    }
    return parts + rest
}

/** Where each letter ends, together with the marks that stand on it. */
private fun letterEnds(text: String): Sequence<Int> {
    val letters = BreakIterator.getCharacterInstance()
    return sequence {
        letters.setText(text)
        while (letters.next() != BreakIterator.DONE) yield(letters.current())
    }
}
