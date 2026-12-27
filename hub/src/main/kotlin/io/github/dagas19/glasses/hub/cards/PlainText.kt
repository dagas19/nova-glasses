package io.github.dagas19.glasses.hub.cards

/** Signs that turn the direction of the letters after them, so that a row reads different from what it says. */
private val turning = Regex("[\u061C\u200E\u200F\u202A-\u202E\u2066-\u2069]")
private val rowEnds = Regex("\r\n|[\r\u0085\u2028\u2029]")
private val control = Regex("""[\p{Cc}&&[^\n]]""")
private val manyEmptyRows = Regex("\n{3,}")

/** Leaves only what can be read: letters, spaces and row ends. */
internal fun plainText(raw: String): String = raw
    .replace(rowEnds, "\n")
    .replace('\t', ' ')
    .replace(control, "")
    .replace(turning, "")
    .replace(manyEmptyRows, "\n\n")
    .trim()
