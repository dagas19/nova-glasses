package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Who

/**
 * The real [LineBuilder]. The place decides who speaks, the engine's mark helps when two places are equally strong.
 * [Line.src] holds only the words that still wait for their translation.
 * A sentence in the language to read gets no line: the wearer understands it. Such words inside a sentence of another
 * language stay, because it needs them.
 */
class TalkLines : LineBuilder {
    private class Row(val id: Int) {
        var who: Int? = null
        var dst = ""
        var src = ""
        var to = 0L
        var guessTo = 0L
        var open = true
        var sent: Line? = null

        /** Only for a row that nobody is named for: what it needs to be asked again. */
        var unnamed: Phrase? = null

        fun message() = Line(id, who, src, dst, maxOf(to, guessTo), open)
    }

    private var people = People()
    private val places = ArrayDeque<Place>()
    private var placesEnd = 0L
    private var wordsEnd = 0L

    private val waiting = mutableListOf<Phrase>()
    private var guesses = listOf<Phrase>()
    private var last: Pair<Phrase, Row>? = null

    private val rows = mutableListOf<Row>()
    private var nextId = 1
    private var sentWho = Who(emptyList())
    private val sentAt = ArrayDeque<Long>()

    override fun newTalk() {
        people = People()
        places.clear()
        placesEnd = 0
        wordsEnd = 0
        waiting.clear()
        guesses = emptyList()
        last = null
        rows.clear()
        sentWho = Who(emptyList())
        sentAt.clear()
    }

    override fun words(e: EngineEvent.Words) {
        val (final, open) = e.words.filter { it.text.isNotEmpty() }.partition { it.final }
        wordsEnd = maxOf(wordsEnd, e.words.maxOfOrNull { it.toMs ?: 0 } ?: 0)
        for (w in final) if (w.kind == WordKind.TRANSLATION) translated(w) else waiting.addWord(w, wordsEnd)
        guesses = mutableListOf<Phrase>().apply {
            open.filter { it.kind == WordKind.ORIGINAL }.forEach { addWord(it, wordsEnd) }
        }
    }

    override fun place(p: Place) {
        places += p
        placesEnd = maxOf(placesEnd, p.at + p.ms)
        while (places.first().at < placesEnd - KEEP_PLACES_MS) places.removeFirst()
        p.now?.let(people::heard)
    }

    override fun take(): List<ToGlasses> {
        while (waiting.isNotEmpty()) {
            val phrase = waiting.first()
            val needed = phrase.kind != WordKind.AS_IS || isInside(phrase) ?: break
            if (needed && !ready(phrase)) break
            waiting.removeFirst()
            if (needed) settle(phrase)
        }
        askAgain()
        showGuesses()
        return messages().also { rows.removeAll { !it.open && wordsEnd - it.to > FIX_WHO_MS } }
    }

    /** Null while the next words can still tell. */
    private fun isInside(p: Phrase): Boolean? {
        if (last?.first?.goesOnIn(p) == true) return true
        val next = (waiting + guesses).firstOrNull { it !== p && it.mark == p.mark }
        return if (next == null && p.mayGoOn(wordsEnd)) null else next != null && next.kind != p.kind && p.goesOnIn(next)
    }

    private fun translated(w: Word) {
        val phrase = waiting.lastOrNull { it.mark == w.mark && it.kind == WordKind.ORIGINAL }
        val (before, row) = last ?: (null to null)
        when {
            phrase != null -> phrase.dst += w.text
            before?.mark == w.mark && row != null && row.open -> row.dst += w.text
            else -> waiting += Phrase(w.mark, WordKind.TRANSLATION, before?.to ?: wordsEnd).apply {
                before?.let { times += it.times }
                dst = w.text
            }
        }
    }

    /** Its translation is here or will not come, and so are the places of all its words. */
    private fun ready(p: Phrase): Boolean {
        val complete = p.read.isNotEmpty() || wordsEnd - p.to > LOST_MS || waiting.any { it !== p && it.dst.isNotEmpty() }
        val placed = placesEnd >= p.to - MISSING_END_MS || places.lastOrNull()?.now == null || !placesAlive()
        return complete && placed
    }

    private fun placesAlive() = places.isNotEmpty() && wordsEnd - placesEnd < PLACES_GONE_MS

    private fun settle(p: Phrase) {
        val shares = shares(p)
        people.learn(p.mark, shares, alone = !placesAlive())
        val who = people.who(p.mark, shares)
        val text = p.read.ifEmpty { p.src }
        for (row in rows) if (row.dst.isNotEmpty() && p.from - row.to > if (row.who == who) pause(row) else PAUSE_MS) row.open = false
        val row = rowOf(who, p.from, text.length)
        row.who = who
        row.unnamed = p.takeIf { who == null }
        // The engine may give one word in two pieces: "meet", "ing".
        val goesOn = last?.let { (before, his) -> his === row && before.kind == WordKind.AS_IS && p.kind == before.kind && before.goesOnIn(p) }
        row.dst = if (goesOn == true) row.dst + text else join(row.dst, text)
        row.to = maxOf(row.to, p.to)
        last = p to row
    }

    /** Every word asks the places around its time, and all words count the same. */
    private fun shares(p: Phrase): Map<Int, Float> {
        val votes = p.times.mapNotNull { (from, to) ->
            places.filter { it.at < to + LATE_MS && it.at + it.ms > from - EARLY_MS }.takeIf { it.isNotEmpty() }
        }
        val sum = mutableMapOf<Int, Float>()
        for (near in votes) for (place in near) for ((id, share) in place.share) {
            sum.merge(id, share * place.ms / near.sumOf { it.ms } / votes.size, Float::plus)
        }
        return sum
    }

    /** The open row of this person when he only goes on, else the next empty one. */
    private fun rowOf(who: Int?, from: Long, letters: Int): Row {
        val his = rows.lastOrNull { it.who == who && it.dst.isNotEmpty() }
        if (who != null && his != null && his.open && from - his.to <= pause(his)) {
            if (his.dst.length + 1 + letters <= FULL_LETTERS) return his
            his.open = false
        }
        return emptyRow(0)
    }

    private fun emptyRow(n: Int): Row {
        while (rows.count { it.dst.isEmpty() } <= n) rows += Row(nextId++)
        return rows.filter { it.dst.isEmpty() }[n]
    }

    /** Short answers wait longer for more, as long as nobody else speaks. */
    private fun pause(row: Row): Long {
        val nobodyElse = rows.none { it !== row && it.dst.isNotEmpty() && it.to > row.to }
        return if (row.dst.length < SHORT_LETTERS && nobodyElse) SHORT_PAUSE_MS else PAUSE_MS
    }

    /** "?" becomes a name when later words or places explain it. */
    private fun askAgain() {
        for (row in rows) {
            val p = row.unnamed ?: continue
            if (wordsEnd - row.to <= FIX_WHO_MS) row.who = people.who(p.mark, shares(p))
            if (row.who != null || wordsEnd - row.to > FIX_WHO_MS) row.unnamed = null
        }
    }

    /** Words without a translation may still change, also their person. They never close or fill a row. */
    private fun showGuesses() {
        rows.forEach {
            it.src = ""
            it.guessTo = 0
        }
        var used = 0
        var before: Row? = null
        var markBefore: String? = null
        for (p in waiting.filter { it.kind == WordKind.ORIGINAL } + guesses) {
            val shares = shares(p)
            if (!placesAlive() && shares.isEmpty() && p.times.size > 1) people.learn(p.mark, shares, alone = true)
            val who = people.who(p.mark, shares)
            val row = before?.takeIf { it.who == who && markBefore == p.mark }
                ?: rows.lastOrNull { it.dst.isNotEmpty() && it.who == who }
                    ?.takeIf { who != null && it.open && p.from - it.to <= pause(it) && it.dst.length + p.src.length < FULL_LETTERS }
                ?: emptyRow(used++).also { it.who = who }
            row.src = join(row.src, p.src)
            row.guessTo = p.to
            before = row
            markBefore = p.mark
        }
    }

    private fun messages(): List<ToGlasses> {
        val now = maxOf(wordsEnd, placesEnd)
        while (sentAt.isNotEmpty() && sentAt.first() <= now - 1000) sentAt.removeFirst()
        val out = mutableListOf<ToGlasses>()
        val who = people.message()
        if (who != sentWho) out += who
        sentWho = who
        for (row in rows) {
            val line = row.message()
            val old = row.sent
            if (line == old || (old == null && line.src.isEmpty() && line.dst.isEmpty())) continue
            val onlyGuess = line.dst == (old?.dst ?: "") && line.open && line.src.isNotEmpty() && line.who == old?.who
            if (onlyGuess && sentAt.size + out.size >= GUESSES_A_SECOND) continue
            row.sent = line
            out += line
        }
        repeat(out.size) { sentAt += now }
        return out
    }

    private fun join(old: String, more: String) =
        if (old.isEmpty() || more.first().isWhitespace()) (old + more).trimStart() else "$old $more"

    private companion object {
        /** Three rows of about 30 letters: what the lens shows at once. */
        const val FULL_LETTERS = 90

        /** One row on the lens. */
        const val SHORT_LETTERS = 30
        const val SHORT_PAUSE_MS = 3000L

        /** The voice goes on a little after the time the engine gives to a word. */
        const val LATE_MS = 80L
        const val EARLY_MS = 20L

        /** No place for so long while words come: the finder is off and the marks decide. */
        const val PLACES_GONE_MS = 2000L

        /** When the microphone is switched off, the last place may be missing. */
        const val MISSING_END_MS = 100L
        const val KEEP_PLACES_MS = 60_000L

        /** A translation that is so late will not come. */
        const val LOST_MS = 5000L

        const val FIX_WHO_MS = 3000L

        /** The rest up to ten messages a second is kept free for finished words. */
        const val GUESSES_A_SECOND = 5
    }
}
