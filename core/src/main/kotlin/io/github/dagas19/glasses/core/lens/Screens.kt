package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.Link

private const val SAY_STEP = 50f
private const val BODY_STEP = 41f
private const val LIST_STEP = 54f

private const val ROWS_ON_HOME = 3
private const val ROWS_A_PAGE = 3
private const val OPTIONS_SHOWN = 4
private const val CLOCK_ROOM = 96f

/** What is wrong, and what to do about it. */
internal data class Notice(val title: String, val say: String)

/** A text that was sent, already clean. [came] = the time of day. */
internal data class SentText(
    val id: String,
    val title: String,
    val paragraphs: List<String>,
    val came: String,
    val untilMs: Long,
    val seen: Boolean = false,
)

internal data class Charge(val percent: Int, val charging: Boolean)

internal fun wordsOf(link: Link) = when (link) {
    Link.CONNECTED -> "Computer connected"
    Link.SEARCHING -> "No computer yet"
    Link.NO_WIFI -> "No Wi-Fi"
    Link.NOT_PAIRED -> "Not linked to a computer"
}

internal fun noticeOf(link: Link) = when (link) {
    Link.CONNECTED -> null
    Link.SEARCHING -> Notice("No connection.", "Looking for your computer.")
    Link.NO_WIFI -> Notice("No Wi-Fi.", "Turn on the hotspot on your phone.")
    Link.NOT_PAIRED -> Notice("Not linked yet.", "Link the glasses on your computer.")
}

internal fun Page.hello(link: Link) {
    val say = widths.wrap(noticeOf(link)?.say ?: "Your computer is connected.", Look.BODY, Look.ROOM)
    rows(say, Look.BASE, Look.BODY, BODY_STEP)
    text(Look.LEFT, Look.BASE - BODY_STEP * say.lastIndex - 56, Look.BIG, "Hello.")
}

internal fun Page.threeMoves() {
    listOf("Tap" to "start, open", "Double tap" to "stop, back", "Swipe" to "look around").forEachIndexed { i, (move, does) ->
        val y = Look.BASE - SAY_STEP * (2 - i)
        text(Look.LEFT, y, Look.SAY, move)
        textTo(Look.RIGHT, y, Look.BODY, does, Look.REST)
    }
}

/** On top of every screen but Home, which shows the same three things beside its big clock. */
internal fun Page.top(time: String, outside: Int?, charge: Charge?) {
    if (time.isNotEmpty()) text(Look.LEFT, Look.TOP, Look.STATUS, time, Look.REST)
    outside?.let {
        val half = widths.width(degrees(it), Look.STATUS) / 2
        text((Look.LEFT + Look.RIGHT) / 2 - half, Look.TOP, Look.STATUS, degrees(it), Look.REST)
    }
    charge?.let { battery(it, Look.TOP, Look.STATUS) }
}

private fun degrees(outside: Int) = "$outside°"

/** Ends at the right edge. A flash before it = it is charging. */
private fun Page.battery(charge: Charge, y: Float, size: Float) {
    val words = "${charge.percent} %"
    textTo(Look.RIGHT, y, size, words, Look.REST)
    if (!charge.charging) return
    val x = Look.RIGHT - widths.width(words, size) - 0.8f * size
    stroke(
        x + 0.3f * size to y - 0.76f * size, x to y - 0.32f * size,
        x + 0.36f * size to y - 0.42f * size, x + 0.06f * size to y,
        width = 3f,
    )
}

internal fun Page.home(time: String, outside: Int?, charge: Charge?, sent: SentText?) {
    var y = Look.BASE
    if (sent != null) {
        val rows = widths.firstRows(sent)
        rows(rows, Look.BASE, Look.BODY, BODY_STEP)
        y -= BODY_STEP * rows.lastIndex + 56
    }
    if (time.isNotEmpty()) text(Look.LEFT, y, Look.BIG, time)
    outside?.let { textTo(Look.RIGHT, y - BODY_STEP, Look.BODY, degrees(it), Look.REST) }
    charge?.let { battery(it, y, Look.BODY) }
}

/** The title and the text run together, and "…" says that there is more. */
private fun FontWidths.firstRows(sent: SentText): List<String> {
    val all = listOfNotNull(
        sent.title.takeIf { it.isNotEmpty() }?.let { "$it:" }, *sent.paragraphs.toTypedArray(),
    ).joinToString(" ").let { wrap(it, Look.BODY, Look.ROOM) }
    if (all.size <= ROWS_ON_HOME) return all
    return all.take(ROWS_ON_HOME - 1) + fit(all[ROWS_ON_HOME - 1] + " " + all[ROWS_ON_HOME], Look.BODY, Look.ROOM)
}

internal fun FontWidths.pagesOf(sent: SentText): List<List<String>> =
    sent.paragraphs.flatMap { wrap(it, Look.SAY, Look.ROOM) }.chunked(ROWS_A_PAGE)

internal fun Page.sentText(sent: SentText, page: Int) {
    val rows = widths.pagesOf(sent).getOrElse(page) { emptyList() }
    rows(rows, Look.BASE, Look.SAY, SAY_STEP)
    val y = Look.BASE - SAY_STEP * rows.lastIndex - 54
    val room = if (sent.came.isEmpty()) Look.ROOM else Look.ROOM - CLOCK_ROOM
    text(Look.LEFT, y, Look.BODY, widths.fit(sent.title.ifEmpty { "Text" }, Look.BODY, room), Look.REST)
    if (sent.came.isNotEmpty()) textTo(Look.RIGHT, y, Look.SMALL, sent.came, Look.REST)
}

internal fun Page.ready(options: Options) {
    text(Look.LEFT, Look.BASE - 2 * SAY_STEP, Look.BODY, "Translate into", Look.REST)
    text(Look.LEFT, Look.BASE - SAY_STEP, Look.SAY, options.toShown)
    text(Look.LEFT, Look.BASE, Look.BODY, "From: ${options.shown(Option.FROM)}", Look.REST)
}

/** Returns where the last row above it may stand, with room between them. */
internal fun Page.notice(n: Notice): Float {
    val say = widths.wrap(n.say, Look.BODY, Look.ROOM).let { if (it.size > 3) it.take(2) + widths.fit("${it[2]} ${it[3]}", Look.BODY, Look.ROOM) else it }
    rows(say, Look.BASE, Look.BODY, BODY_STEP)
    val y = Look.BASE - BODY_STEP * say.lastIndex - SAY_STEP
    text(Look.LEFT, y, Look.SAY, n.title)
    return y - 54
}

internal fun Page.status(charge: Charge?, link: Link) {
    charge?.let {
        text(Look.LEFT, 340f, Look.BIG, "${it.percent} %")
        textTo(Look.RIGHT, 340f, Look.BODY, if (it.charging) "Charging" else "Battery", Look.REST)
    }
    val wifi = when (link) {
        Link.NO_WIFI -> "Not connected"
        Link.NOT_PAIRED -> "Not checked"
        else -> "Connected"
    }
    val computer = when (link) {
        Link.CONNECTED -> "Connected"
        Link.NOT_PAIRED -> "Not linked"
        else -> "Not connected"
    }
    listOf("Wi-Fi" to wifi, "Computer" to computer).forEachIndexed { i, (name, value) ->
        val y = Look.BASE - LIST_STEP * (1 - i)
        text(Look.LEFT, y, Look.BODY, name, Look.REST)
        textTo(Look.RIGHT, y, Look.BODY, value)
    }
}

/**
 * The row you are on is bigger, not boxed. While it changes, its value stands between two arrows.
 * The height has a line above and below the picture: it is right when the eye sees both.
 */
internal fun Page.settings(options: Options, on: Option, changing: Boolean) {
    val first = (on.ordinal - 1).coerceIn(0, Option.entries.size - OPTIONS_SHOWN)
    for (o in Option.entries.drop(first).take(OPTIONS_SHOWN)) {
        val y = Look.BASE - LIST_STEP * (first + OPTIONS_SHOWN - 1 - o.ordinal)
        val size = if (o == on) Look.SAY else Look.BODY
        val light = if (o == on) Look.FULL else if (changing) Look.OLD else Look.REST
        val value = options.shown(o)
        text(Look.LEFT, y, size, o.shown, light)
        if (o != on || !changing) {
            textTo(Look.RIGHT, y, size, value, light)
            continue
        }
        textTo(Look.RIGHT - 18, y, size, value)
        val left = Look.RIGHT - 18 - widths.width(value, size) - 11
        val middle = y - 10
        stroke(left to middle - 7, left - 7 to middle, left to middle + 7, width = 3f)
        stroke(Look.RIGHT - 8 to middle - 7, Look.RIGHT - 1 to middle, Look.RIGHT - 8 to middle + 7, width = 3f)
    }
    if (on == Option.HEIGHT && changing) {
        for (y in listOf(Look.TOP - 30, Look.FLOOR + 14)) stroke(Look.LEFT to y, Look.RIGHT to y, width = 3f)
    }
    if (on == Option.BRIGHTNESS) {
        val end = Look.LEFT + Look.ROOM * options.brightness / BRIGHTEST
        stroke(Look.LEFT to 468f, Look.RIGHT to 468f, light = Look.TRACK)
        stroke(Look.LEFT to 468f, end to 468f)
    }
}
