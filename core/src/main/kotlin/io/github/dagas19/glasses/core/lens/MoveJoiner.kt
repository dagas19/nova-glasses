package io.github.dagas19.glasses.core.lens

/**
 * The tap that opened the app must not also turn the page. A key without a time ([downTime] 0) counts:
 * nobody may get stuck because the system does not fill it in.
 */
fun startedHere(downTime: Long, shownAt: Long) = downTime == 0L || downTime >= shownAt

/** The glasses send 2 or 3 key events for one move. This joins them into one. */
class MoveJoiner(private val windowMs: Long = 240) {
    private val keysDown = mutableSetOf<Int>()
    private var last: Move? = null
    private var lastTime = 0L

    /** Returns the move on its first event, and null for everything that belongs to it. */
    fun key(code: Int, down: Boolean, time: Long): Move? {
        val move = moveOf(code) ?: return null
        if (down) {
            val held = !keysDown.add(code)
            if (held && last == move) {
                lastTime = time
                return null
            }
            return join(move, time)
        }
        if (keysDown.remove(code)) {
            if (last == move) lastTime = time
            return null
        }
        return join(move, time)
    }

    private fun join(move: Move, time: Long): Move? {
        val same = move == last && time - lastTime < windowMs
        last = move
        lastTime = time
        return if (same) null else move
    }

    companion object {
        /** Android's key codes. 183, 184 and 202 were seen by one project only; which is which is a guess. */
        fun moveOf(code: Int): Move? = when (code) {
            66, 160, 23, 202 -> Move.TAP // enter, number pad enter, centre
            4 -> Move.DOUBLE_TAP // back
            22, 20, 183 -> Move.FORWARD // right, down, red
            21, 19, 184 -> Move.BACK // left, up, green
            186 -> Move.LONG_PRESS // blue
            else -> null
        }
    }
}
