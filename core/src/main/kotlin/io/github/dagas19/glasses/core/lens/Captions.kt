package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.direction.PlaceTag
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Person
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private const val WORDS = 72f
private const val NAME_ROOM = 27f
private const val ARROW = 60f

private const val FINISHED_ROWS = 3
private const val OLDER_ROWS = 3
private const val HIGHEST = 270f

private const val KEEP_LINES = 100
private const val LINES_TOGETHER = 6
private const val NEW_ROW_AFTER_MS = 2_000L
private const val MS_PER_LETTER = 40L
private const val MISSED_SHOWN_MS = 10_000L
private const val ARROW_STAYS_MS = 700L

private enum class Side { LEFT, RIGHT, BEHIND }

/**
 * Who said what, as rows that only ever move up, by whole rows. [lay] places what came in since the last time;
 * until then [draw] shows the same picture.
 *
 * Rows are counted from the start of the talk. When a guess gets shorter its last row stays empty for a while:
 * pulling everything down again would be a second movement for nothing.
 */
internal class Captions(private val widths: FontWidths) {
    /** A line, or a gap when [line] is null. [goesOn] = on the same row as the end of the line before. */
    private class Entry(var id: Int?, var line: Line?, val goesOn: Boolean) {
        /** Set when the talk goes on without the hub knowing this line: it keeps the name it had. */
        var label: String? = null
        var changedAt = 0L
        var finishedAt: Long? = null

        val open get() = line?.open == true
        val gap get() = line == null

        /** False when the hub has moved its words to another line. */
        val shown get() = line?.let { it.src.isNotEmpty() || it.dst.isNotEmpty() } ?: true
    }

    private class Row(
        val pieces: List<Piece>,
        val runs: List<Run>,
        val label: String?,
        val newSpeaker: Boolean,
        val current: Boolean,
    )

    /** [open] as it was when it was laid. */
    private class Run(val text: String, val entry: Entry, val original: Boolean, val open: Boolean = entry.open)

    private class Arrow(val rows: IntRange, val side: Side?, val newName: String?)

    private val entries = mutableListOf<Entry>()
    private var people = emptyList<Person>()

    private var wrapped = mapOf<List<String>, List<List<Piece>>>()
    private var rows = emptyList<Row>()
    private var first = 0
    private var top = 0
    private var bottom = 0

    /** The rows of the one who talks now. The arrow stands on the first one in sight, beside the name. */
    private var arrow: Arrow? = null

    /** A row kept free for somebody who has begun to speak and has no words yet. */
    private var waiting = false
    private var place: Int? = null
    private var side: Side? = null
    private var silentSince: Long? = null

    private var missed = 0
    private var missedAt = 0L

    /** The row after the last one shown while the wearer reads older lines. */
    private var olderEnd: Int? = null

    var size = CaptionSize.NORMAL
        set(value) {
            if (field == value) return
            field = value
            wrapped = emptyMap()
            first = 0
            top = 0
            bottom = 0
            olderEnd = null
            changed = true
        }

    /** There is something [lay] has not placed yet. */
    var changed = false
        private set

    val empty get() = entries.none { it.shown }
    val readingOlder get() = olderEnd != null

    fun clear() {
        entries.clear()
        people = emptyList()
        rows = emptyList()
        first = 0
        top = 0
        bottom = 0
        missed = 0
        waiting = false
        silent()
        olderEnd = null
        changed = true
    }

    fun line(l: Line, now: Long) {
        val entry = entries.find { it.id == l.id } ?: begin(l.id, l.who, now)
        if (entry.finishedAt != null) {
            if (entry.line?.who == l.who) return
            entry.line = entry.line?.copy(who = l.who)
            changed = true
            return
        }
        entry.line = l.copy(src = clean(l.src), dst = clean(l.dst))
        entry.changedAt = now
        if (!l.open) entry.finishedAt = now
        changed = true
    }

    fun people(all: List<Person>) {
        people = all
        changed = true
    }

    /** After a new connection. What was translated stays to be read, words that will never be translated go. */
    fun sync(all: List<Person>, lines: List<Line>, now: Long) {
        val known = lines.map { it.id }.toSet()
        entries.removeAll { it.open && it.id !in known && it.line?.dst.isNullOrEmpty() }
        entries.filter { it.id !in known }.forEach(::seal)
        people(all)
        lines.forEach { line(it, now) }
    }

    /** A new talk: its people are counted from the start again, so what stands here keeps the names it had. */
    fun seal() {
        entries.forEach(::seal)
        people = emptyList()
    }

    private fun seal(e: Entry) {
        if (e.id == null) return
        e.label = labelOf(e)
        e.id = null
        e.line = e.line?.copy(open = false)
    }

    /** Some sound is lost: one mark, however often it happens before the next words. */
    fun gap() {
        if (entries.lastOrNull { it.shown }?.gap != false) return
        entries += Entry(null, null, goesOn = false)
        waiting = false
        changed = true
    }

    fun heard(tag: PlaceTag) {
        val now = tag.place.now?.takeIf { !tag.place.own }
        if (now == null) {
            if (place != null && silentSince == null) silentSince = tag.place.at
            return
        }
        silentSince = null
        val from = tag.turn?.let { sideOf(it, side.takeIf { place == now }) }
        if (place == now && side == from) return
        place = now
        side = from
        changed = true
    }

    /** Nobody speaks. */
    fun silent() {
        if (place != null) changed = true
        place = null
        side = null
        silentSince = null
    }

    fun timePasses(now: Long) {
        silentSince?.let { if (now >= it + ARROW_STAYS_MS) silent() }
        if (missed > 0 && now >= missedAt + MISSED_SHOWN_MS) {
            missed = 0
            changed = true
        }
    }

    fun nextTimes(): List<Long> = listOfNotNull(
        silentSince?.plus(ARROW_STAYS_MS),
        (missedAt + MISSED_SHOWN_MS).takeIf { missed > 0 },
    )

    /** Never more rows than are shown, or some would be skipped. */
    private val olderStep get() = minOf(OLDER_ROWS, mostRows(Look.BASE) - 1)

    /** False when there is nothing older. */
    fun older(): Boolean {
        val end = olderEnd ?: bottom
        if (olderEnd == null && top <= first) return false
        val next = maxOf(end - olderStep, first + mostRows(Look.BASE) - 1)
        if (next >= end) return false
        olderEnd = next
        missed = 0
        return true
    }

    /** False when the newest are shown already. */
    fun newer(): Boolean {
        val end = olderEnd ?: return false
        olderEnd = (end + olderStep).takeIf { it < bottom }
        return true
    }

    fun newest() {
        olderEnd = null
    }

    fun lay(now: Long) {
        changed = false
        dropOldest()
        val fresh = bottom == 0
        rows = rowsOfAll()
        val after = first + rows.size
        findArrow(after)
        bottom = maxOf(bottom, if (waiting) after + 1 else after)
        val living = rows.indexOfFirst { row -> row.runs.any { it.entry.open } }
        val from = when {
            living >= 0 -> first + living
            waiting -> after
            else -> null
        }
        val highest = maxOf(top, bottom - mostRows(Look.BASE), if (from == null) 0 else from - FINISHED_ROWS)
        if (!fresh) countMissed(top until highest, now)
        top = highest
    }

    private fun dropOldest() {
        if (olderEnd != null) return
        while (entries.size > KEEP_LINES) {
            if (!entries.first().shown) {
                entries.removeAt(0)
                continue
            }
            val oldest = together().first()
            first += wrap(runsOf(oldest)).size
            entries.subList(0, entries.indexOf(oldest.last()) + 1).clear()
        }
    }

    /** Lines of one person that follow each other are one text, so short answers do not cost a row each. */
    private fun together(): List<List<Entry>> {
        val all = mutableListOf<MutableList<Entry>>()
        for (e in entries.filter { it.shown }) {
            val before = all.lastOrNull()?.last()
            if (e.goesOn && before != null && samePerson(before, e)) all.last() += e else all += mutableListOf(e)
        }
        return all
    }

    /** Decided once, when a line begins: a line must not jump to another row because we learn more about it. */
    private fun begin(id: Int, who: Int?, now: Long): Entry {
        val shown = entries.filter { it.shown }
        val before = shown.lastOrNull()
        val sameTalk = before?.id != null
        val soon = before != null && sameTalk && before.line?.who == who && now - before.changedAt < NEW_ROW_AFTER_MS
        val full = shown.takeLast(LINES_TOGETHER - 1).let { it.size == LINES_TOGETHER - 1 && it.all(Entry::goesOn) }
        waiting = false
        return Entry(id, null, goesOn = soon && !full).also { entries += it }
    }

    private fun samePerson(a: Entry, b: Entry) =
        !a.gap && !b.gap && (a.id == null) == (b.id == null) && a.line?.who == b.line?.who

    private fun rowsOfAll(): List<Row> {
        val used = mutableMapOf<List<String>, List<List<Piece>>>()
        val all = together()
        var before: Entry? = null
        val laid = all.flatMapIndexed { i, texts ->
            val runs = runsOf(texts)
            val pieces = wrap(runs).also { used[runs.map(Run::text)] = it }
            val speaker = before?.let { !samePerson(it, texts.first()) } ?: true
            before = texts.last()
            pieces.mapIndexed { row, words ->
                Row(words, runs, labelOf(texts), speaker && row == 0, i == all.lastIndex && !waiting)
            }
        }
        wrapped = used
        return laid
    }

    private fun runsOf(texts: List<Entry>): List<Run> = texts.flatMap { e ->
        val line = e.line ?: return@flatMap listOf(Run("", e, original = false))
        listOf(Run(line.dst, e, original = false), Run(if (line.open || line.dst.isEmpty()) line.src else "", e, original = true))
            .filter { it.text.isNotEmpty() }
    }

    private fun wrap(runs: List<Run>): List<List<Piece>> {
        if (runs.singleOrNull()?.entry?.gap == true) return listOf(emptyList())
        val texts = runs.map(Run::text)
        return wrapped[texts] ?: widths.wrap(texts, size.size, Look.RIGHT - WORDS)
    }

    /** Null = a gap has no speaker. Empty = not sure who, and no translation yet: too early for a question mark. */
    private fun labelOf(texts: List<Entry>): String? {
        if (texts.first().gap) return null
        val label = labelOf(texts.first())
        return if (label == UNSURE && texts.all { it.line?.dst.isNullOrEmpty() }) "" else label
    }

    private fun labelOf(e: Entry): String = e.label ?: labelOf(people.find { it.id == e.line?.who })

    private fun labelOf(p: Person?) = p?.takeIf { it.sure }?.let { clean(it.label) } ?: UNSURE

    private fun findArrow(after: Int) {
        arrow = null
        val speaks = place ?: return
        val speaker = people.find { it.place == speaks }
        val person = speaker?.id
        val theirs = entries.lastOrNull { it.open && it.shown && person != null && it.line?.who == person }
            ?: entries.lastOrNull { it.shown }?.takeIf { e ->
                val who = e.line?.who
                if (e.open) people.none { it.id == who } else e.id != null && person != null && who == person
            }
        val row = rows.indexOfLast { row -> theirs != null && row.pieces.any { row.runs[it.run].entry === theirs } }
        if (row < 0) {
            waiting = true
            arrow = Arrow(after..after, side, speaker?.takeIf { it.sure }?.let(::labelOf))
        } else {
            arrow = Arrow(first + rows.indexOfFirst { it.runs === rows[row].runs }..first + row, side, newName = null)
        }
    }

    private fun countMissed(gone: IntRange, now: Long) {
        for (row in gone.filter { it >= first }.mapNotNull { rows.getOrNull(it - first) }) {
            for (e in row.pieces.map { row.runs[it.run].entry }.distinct()) {
                val end = first + rows.indexOfLast { other -> other.pieces.any { other.runs[it.run].entry === e } }
                val finished = e.finishedAt
                if (end !in gone || row !== rows[end - first] || finished == null) continue
                if (now - finished < (e.line?.dst?.length ?: 0) * MS_PER_LETTER) {
                    missed++
                    missedAt = now
                }
            }
        }
    }

    private fun mostRows(base: Float, highest: Float = HIGHEST) = floor((base - highest) / size.step).toInt() + 1

    /** [base] = where the last row stands. [asleep] = nobody listens now. */
    fun draw(page: Page, base: Float, asleep: Boolean) {
        if (mostRows(base) < 1) return
        val older = olderEnd
        if (older == null) {
            // The number of missed lines stands above the rows, and the status row above that.
            val room = if (missed > 0) mostRows(base, HIGHEST + LINE_ABOVE).coerceAtLeast(1) else mostRows(base)
            drawRows(page, maxOf(top, bottom - room) until bottom, base, asleep)
            return
        }
        val most = mostRows(base)
        drawRows(page, maxOf(first, older - most + 1) until older, base - size.step, asleep)
        val newer = rows.drop(older - first).flatMap { row -> row.pieces.map { row.runs[it.run].entry } }.distinct().size
        if (newer > 0) page.text(WORDS, base, Look.SMALL, "+$newer newer", Look.REST)
    }

    private fun drawRows(page: Page, shown: IntRange, base: Float, asleep: Boolean) {
        val y = { row: Int -> base - (shown.last - row) * size.step }
        var named = false
        for (at in shown) {
            val row = rows.getOrNull(at - first) ?: continue
            val light = if (asleep) Look.OLD else if (row.current && olderEnd == null) Look.FULL else Look.REST
            if (row.label == null) {
                for (i in 0..2) page.dot(WORDS + 4 + i * 14, y(at) - 8, 4f, Look.OLD)
                named = true
                continue
            }
            if (row.label.isNotEmpty() && (row.newSpeaker || !named)) name(page, y(at), row.label, light)
            named = true
            for (piece in row.pieces) {
                val run = row.runs[piece.run]
                val words = if (run.original) minOf(light, ORIGINAL) else if (run.open && !asleep) Look.FULL else light
                page.text(WORDS + piece.x, y(at), size.size, piece.text, words)
            }
        }
        if (olderEnd != null) return
        val above = y(shown.first) - LINE_ABOVE
        if (missed > 0 && above >= HIGHEST) page.text(Look.LEFT, above, Look.SMALL, "+$missed", Look.REST)
        val now = arrow?.takeIf { !asleep } ?: return
        val at = now.rows.firstOrNull { it in shown } ?: return
        now.newName?.let { name(page, y(at), it, Look.FULL) }
        arrow(page, y(at) - size.size * MIDDLE_OF_LETTERS, now.side)
    }

    private fun name(page: Page, y: Float, label: String, light: Float) =
        page.text(Look.LEFT, y, Look.BODY, page.widths.fit(label, Look.BODY, NAME_ROOM), light)

    private fun arrow(page: Page, y: Float, side: Side?) = when (side) {
        Side.LEFT -> page.stroke(ARROW + 3 to y - 7, ARROW - 4 to y, ARROW + 3 to y + 7, width = 3f)
        Side.RIGHT -> page.stroke(ARROW - 3 to y - 7, ARROW + 4 to y, ARROW - 3 to y + 7, width = 3f)
        Side.BEHIND -> page.stroke(ARROW - 6 to y - 3, ARROW to y + 4, ARROW + 6 to y - 3, width = 3f)
        null -> Unit
    }

    /** Where the last row stands when it may not go below [y]: up by whole rows. */
    fun under(y: Float): Float = Look.BASE - ceil((Look.BASE - y) / size.step) * size.step

    private companion object {
        const val UNSURE = "?"
        const val ORIGINAL = 0.66f
        const val LINE_ABOVE = 34f
        const val MIDDLE_OF_LETTERS = 0.34f
    }
}

private const val FRONT = 20f
private const val BACK = 135f
private const val SAME_SIDE = 8f

/** The side where he was before is left a little later, so the arrow does not tremble. */
private fun sideOf(turn: Float, before: Side?): Side? {
    val away = abs(turn)
    val front = if (before == Side.LEFT || before == Side.RIGHT) FRONT - SAME_SIDE else FRONT
    val back = if (before == Side.BEHIND) BACK - SAME_SIDE else BACK
    return when {
        away >= back -> Side.BEHIND
        away <= front -> null
        turn < 0 -> Side.LEFT
        else -> Side.RIGHT
    }
}
