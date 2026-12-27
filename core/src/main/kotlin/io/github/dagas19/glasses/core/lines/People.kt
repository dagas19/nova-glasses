package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.wire.Person
import io.github.dagas19.glasses.core.wire.Who

/** Everybody heard in this talk: one place in the room each, and the marks the engine gave them. */
internal class People {
    private class Known(val id: Int, var place: Int?) {
        val marks = mutableMapOf<String, Int>()
        var strange = 0
        val sure get() = strange < SWAP_PHRASES

        fun marksOf(stream: String) = marks.filterKeys { streamOf(it) == stream }

        /** Marks of two engine streams say nothing about each other, so only those of the same stream count. */
        fun usually(mark: String) = marksOf(streamOf(mark)).maxByOrNull { it.value }?.key == mark
    }

    private val all = mutableListOf<Known>()
    private var stream = ""

    /** A voice at [place], maybe before its first word. While somebody has no place yet, his words must tell if it is his. */
    fun heard(place: Int) {
        if (at(place) == null && all.none { it.place == null && it.marksOf(stream).isNotEmpty() }) add(place)
    }

    /** Learns from a whole phrase. [alone] = there are no places to go by, only marks. */
    fun learn(mark: String?, shares: Map<Int, Float>, alone: Boolean) {
        if (mark != null) stream = streamOf(mark)
        val (first, second) = topTwo(shares)
        if (first == null) {
            if (alone && mark != null && all.none { mark in it.marks }) add(null).marks[mark] = 1
            return
        }
        if (second != null && !clear(first, second)) return
        val person = at(first.key)
            ?: all.firstOrNull { it.place == null && mark in it.marks }?.also { it.place = first.key }
            ?: add(first.key)
        if (mark == null) return
        val known = person.marksOf(stream).values.sum() >= SWAP_PHRASES && !person.usually(mark)
        if (known && all.count { it !== person && it.usually(mark) } == 1) {
            person.strange++
        } else {
            person.strange = 0
            person.marks.merge(mark, 1, Int::plus)
        }
    }

    /** The id of the one who said a phrase, null when not sure. */
    fun who(mark: String?, shares: Map<Int, Float>): Int? {
        val (first, second) = topTwo(shares)
        val person = when {
            first == null -> all.filter { mark in it.marks }.singleOrNull()
            second == null || clear(first, second) -> at(first.key)
            else -> listOfNotNull(at(first.key), at(second.key)).filter { mark != null && it.usually(mark) }.singleOrNull()
        }
        return person?.takeIf { it.sure }?.id
    }

    fun message() = Who(all.map { Person(it.id, label(it.id), it.place, it.sure) })

    private fun at(place: Int) = all.firstOrNull { it.place == place }

    private fun add(place: Int?) = Known(all.size + 1, place).also { all += it }

    private fun topTwo(shares: Map<Int, Float>): Pair<Map.Entry<Int, Float>?, Map.Entry<Int, Float>?> {
        val best = shares.entries.filter { it.value > 0 }.sortedWith(compareBy({ -it.value }, { it.key }))
        return best.getOrNull(0) to best.getOrNull(1)
    }

    private fun clear(first: Map.Entry<Int, Float>, second: Map.Entry<Int, Float>) = first.value > CLEAR * second.value

    /** A to Z, then A2 to Z2. */
    private fun label(id: Int): String {
        val round = (id - 1) / 26
        return ('A' + (id - 1) % 26).toString() + if (round > 0) "${round + 1}" else ""
    }

    private companion object {
        /** A mark is "stream:mark": each new stream of the engine counts its speakers from 1 again. */
        fun streamOf(mark: String) = mark.substringBefore(':', "")

        /** Direction decides alone when the first place is this much stronger than the second, as in the bench. */
        const val CLEAR = 1.2f

        /** So many phrases in a row with the mark of somebody else: maybe two people changed places. */
        const val SWAP_PHRASES = 2
    }
}
