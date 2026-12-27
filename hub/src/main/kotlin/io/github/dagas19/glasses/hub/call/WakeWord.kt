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

    /**
     * [text] = all of the sentences being spoken, each time from their start. [finished] = this text will not change
     * again, and the next text is a new one. Null when it is not meant for Nova.
     */
    fun heard(text: String, finished: Boolean, atMs: Long): Heard? {
        if (text.none(Char::isLetterOrDigit)) return null
        val start = began ?: atMs
        began = if (finished) null else start

        val name = NAME.findAll(text).lastOrNull()
        if (name == null && start !in open) return null
        val request = text.substring(name?.range?.last?.plus(1) ?: 0).dropWhile { !it.isLetterOrDigit() }.trimEnd()
        if (!finished) return Heard.Calling(request)

        val named = name != null || openedByName
        open = if (request.isEmpty()) atMs..atMs + OPEN_MS else LongRange.EMPTY
        openedByName = request.isEmpty()
        return if (request.isEmpty()) Heard.Calling("") else Heard.Request(request, named)
    }

    /** An answer was shown and spoken to its end. What began before that may be the answer's own sound. */
    fun answered(atMs: Long) {
        open = atMs..atMs + OPEN_MS
        openedByName = false
    }

    companion object {
        const val OPEN_MS = 8_000L

        /** The name at the start of a sentence, but not the start of a longer word, as in "Novak" or "Nova's". */
        private val NAME = Regex(
            """(?:^|[.?!…。？！][^\p{L}\p{N}]*\s)[^\p{L}\p{N}]*(?:hey[^\p{L}\p{N}]+)?nova(?![\p{L}\p{N}]|['’]\p{L})""",
            RegexOption.IGNORE_CASE,
        )
    }
}
