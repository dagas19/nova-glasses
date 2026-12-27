package io.github.dagas19.glasses.probe

import android.view.KeyEvent

enum class Move(val label: String) {
    TAP("TAP"),
    DOUBLE_TAP("DOUBLE TAP"),
    FORWARD("SWIPE FORWARD"),
    BACK("SWIPE BACK"),
    LONG_PRESS("LONG PRESS"),
    SIDE_SHORT("SIDE BUTTON SHORT"),
    SIDE_LONG("SIDE BUTTON LONG"),
}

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

    fun join(move: Move, time: Long): Move? {
        val same = move == last && time - lastTime < windowMs
        last = move
        lastTime = time
        return if (same) null else move
    }

    companion object {
        /** 183, 184 and 202 were seen by one project only; which is which is a guess. */
        fun moveOf(code: Int): Move? = when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, 202 -> Move.TAP
            KeyEvent.KEYCODE_BACK -> Move.DOUBLE_TAP
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PROG_RED -> Move.FORWARD
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PROG_GREEN -> Move.BACK
            KeyEvent.KEYCODE_PROG_BLUE -> Move.LONG_PRESS
            else -> null
        }
    }
}
