package io.github.dagas19.glasses.hub.call

/**
 * Takes email addresses out of an answer, also spelled ones as in "ann at example dot com": Claude knows the one of the
 * account it is signed in with, and strangers can ask. The answer comes in pieces that may split an address, so its last
 * words are held back until it is sure that they are none.
 */
internal class AddressGuard {
    private var held = ""

    /** Returns what can be shown now. */
    fun add(words: String): String {
        held += words
        val whole = held.dropLastWhile { !it.isWhitespace() }
        val safe = UNFINISHED.find(whole)?.range?.first ?: whole.length
        return clean(held.take(safe)).also { held = held.drop(safe) }
    }

    /** Returns the rest. Nothing more comes. */
    fun end(): String = clean(held).also { held = "" }

    private fun clean(text: String) = ADDRESS.replace(text) { found ->
        HIDDEN + found.value.takeLastWhile { it in ".,!?" }
    }

    companion object {
        const val HIDDEN = "[hidden]"

        /** "j o h n dot smith" */
        private const val NAME = """(?:[^\s@],?\s+)*[^\s@]+(?:\s+(?:dot|point|underscore|dash|hyphen|minus|plus)\s+[^\s@]+)*"""
        private const val AT = """[(\[]?at(?:\s+sign)?[)\]]?"""

        /** "Book it at example.com" is no address, "ann at gmail.com" is one. */
        private const val MAIL = """(?:gmail|googlemail|outlook|hotmail|live|icloud|me|mac|yahoo|proton|protonmail|gmx|aol)\.\p{L}{2,}\S*"""
        private const val MORE = """(?:\s+[(\[]?dot[)\]]?\s+\S+)"""

        private val ADDRESS = Regex(
            """(?<!\S)(?:$NAME\s+@(?:\s+\S+|\S+)$MORE*|\S+@\s+\S+$MORE*|\S*@\S*$MORE*""" +
                """|$NAME\s+$AT\s+(?:\S+$MORE+|$MAIL)|$NAME\s+[(\[]at[)\]]\s+\S*[^\s.]\.\p{L}{2,}\S*)""",
            RegexOption.IGNORE_CASE,
        )

        /** Whole words at the end that may be the start of an address. */
        private val UNFINISHED = Regex(
            """(?<!\S)(?:$NAME(?:\s+(?:dot|point|underscore|dash|hyphen|minus|plus))?(?:\s+(?:$AT|\S*@\S*)""" +
                """(?:\s+\S+$MORE*(?:\s+[(\[]?dot[)\]]?)?)?)?|\S*@\S*(?:\s+\S+)?$MORE*(?:\s+[(\[]?dot[)\]]?)?)\s*$""",
            RegexOption.IGNORE_CASE,
        )
    }
}
