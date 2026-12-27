package io.github.dagas19.glasses.hub.line

/** After 5 wrong tries an address is closed for a minute, also for the right key. */
internal class WrongTries(private val now: () -> Long) {
    private class Tries(val count: Int, val until: Long)

    private val byAddress = mutableMapOf<String, Tries>()

    /** Null = come in, else the reason for the Bye. */
    fun judge(address: String, right: Boolean): String? = synchronized(this) {
        byAddress.values.removeIf { it.until <= now() }
        val before = byAddress[address]?.count ?: 0
        if (before >= MOST) return "wait"
        if (right) return null
        byAddress[address] = Tries(before + 1, now() + CLOSED_MS)
        return "wrong_key"
    }

    companion object {
        const val MOST = 5
        const val CLOSED_MS = 60_000L
    }
}
