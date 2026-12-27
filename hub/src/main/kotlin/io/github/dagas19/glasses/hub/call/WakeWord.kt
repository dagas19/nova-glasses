package io.github.dagas19.glasses.hub.call

sealed interface Heard {
    /** The wearer is talking to Nova and is not finished. [soFar] is empty after the name alone. */
    data class Calling(val soFar: String) : Heard

    /** [named] false = it only counts because it came soon after an answer. */
    data class Request(val text: String, val named: Boolean = true) : Heard
}

/**
 * Finds what is said to Nova in the text of one talk. Make a new one for each talk.
 * All times are on one clock of the caller's choice, in milliseconds.
 */
class WakeWord {
    /** A sentence that begins in this time is a request without the name. */
    private var open = LongRange.EMPTY
    private var openedByName = false
    private var began: Long? = null

    /** The newest request, as long as the next sentence may still belong to it. */
    private var last: Last? = null

    /** What the sentence being spoken goes on with. This is settled when it begins. */
    private var goesOnWith: Last? = null

    private class Last(val request: Heard.Request, val firstAt: Long, val at: Long, val by: String?)

    /**
     * [text] = all of the sentences being spoken, each time from their start. [finished] = this text will not change
     * again, and the next text is a new one. [from] and [to] = who speaks its first and its last word. Null when it is
     * not meant for Nova.
     */
    fun heard(text: String, finished: Boolean, atMs: Long, from: String? = null, to: String? = from): Heard? {
        if (text.none(Char::isLetterOrDigit)) return null
        if (began == null) goesOnWith = last?.takeIf { it.by == from && atMs - it.at <= GOES_ON_MS && atMs - it.firstAt <= LONGEST_MS }
        val start = began ?: atMs
        began = if (finished) null else start

        val name = NAME.findAll(text).lastOrNull()
        val before = goesOnWith?.takeIf { name == null }
        if (name == null && before == null && start !in open) return null
        val words = text.substring(name?.range?.last?.plus(1) ?: 0).dropWhile { !it.isLetterOrDigit() }.trimEnd()
        val request = if (before == null) words else "${before.request.text} ${text.trim()}"
        if (!finished) return Heard.Calling(request)
        if (before != null) {
            return Heard.Request(request, before.request.named).also { last = Last(it, before.firstAt, atMs, to) }
        }

        val named = name != null || openedByName
        open = if (request.isEmpty()) atMs..atMs + OPEN_MS else LongRange.EMPTY
        openedByName = request.isEmpty()
        if (request.isEmpty()) return Heard.Calling("")
        return Heard.Request(request, named).also { last = Last(it, atMs, atMs, to) }
    }

    /** The engine took back the sentence that had begun. Returns the request it seemed to go on with. */
    fun nothing(): Heard.Request? {
        val before = goesOnWith?.takeIf { began != null }
        began = null
        goesOnWith = null
        return before?.request
    }

    /** The answer begins, or the request was carried out: what is said now is a new sentence. */
    fun settled() {
        last = null
    }

    /** An answer was shown and spoken to its end. What began before that may be the answer's own sound. */
    fun answered(atMs: Long) {
        open = atMs..atMs + OPEN_MS
        openedByName = false
    }

    companion object {
        const val OPEN_MS = 8_000L

        /** A sentence of the same speaker that begins so soon after a request belongs to it. */
        const val GOES_ON_MS = 1_500L

        /** Somebody who talks on and on gets an answer all the same. */
        const val LONGEST_MS = 20_000L

        /** The name at the start of a sentence, but not the start of a longer word, as in "Novak" or "Nova's". */
        private val NAME = Regex(
            """(?:^|[.?!…。？！][^\p{L}\p{N}]*\s)[^\p{L}\p{N}]*(?:hey[^\p{L}\p{N}]+)?nova(?![\p{L}\p{N}]|['’]\p{L})""",
            RegexOption.IGNORE_CASE,
        )
    }
}
