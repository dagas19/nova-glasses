package io.github.dagas19.glasses.probe

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveJoinerTest {
    private val joiner = MoveJoiner()
    private var time = 10_000L

    /** Key down and up, [wait] ms after the one before. */
    private fun press(code: Int, wait: Long): List<Move> {
        time += wait
        val down = joiner.key(code, true, time)
        time += 10
        return listOfNotNull(down, joiner.key(code, false, time))
    }

    @Test
    fun `a swipe forward sends right and down but is one move`() {
        val moves = press(KeyEvent.KEYCODE_DPAD_RIGHT, 0) + press(KeyEvent.KEYCODE_DPAD_DOWN, 30)
        assertEquals(listOf(Move.FORWARD), moves)
    }

    @Test
    fun `a swipe back sends three keys but is one move`() {
        val moves = press(KeyEvent.KEYCODE_DPAD_LEFT, 0) + press(KeyEvent.KEYCODE_DPAD_LEFT, 150) +
            press(KeyEvent.KEYCODE_DPAD_UP, 150)
        assertEquals(listOf(Move.BACK), moves)
    }

    @Test
    fun `two back keys are one double tap, and a later one is new`() {
        val moves = press(KeyEvent.KEYCODE_BACK, 0) + press(KeyEvent.KEYCODE_BACK, 100) +
            press(KeyEvent.KEYCODE_BACK, 600)
        assertEquals(listOf(Move.DOUBLE_TAP, Move.DOUBLE_TAP), moves)
    }

    @Test
    fun `different moves close together both count`() {
        val moves = press(KeyEvent.KEYCODE_DPAD_RIGHT, 0) + press(KeyEvent.KEYCODE_ENTER, 20)
        assertEquals(listOf(Move.FORWARD, Move.TAP), moves)
    }

    @Test
    fun `a key held for long is one move`() {
        val moves = (0..20).mapNotNull { joiner.key(KeyEvent.KEYCODE_PROG_BLUE, true, 1000L + it * 400) }
        assertEquals(listOf(Move.LONG_PRESS), moves)
    }

    @Test
    fun `an up without a down still counts`() {
        assertEquals(Move.TAP, joiner.key(KeyEvent.KEYCODE_ENTER, false, 1000))
    }

    @Test
    fun `a key from before our screen does not count, one without a time does`() {
        assertFalse(startedHere(downTime = 900, shownAt = 1000))
        assertTrue(startedHere(downTime = 1000, shownAt = 1000))
        assertTrue(startedHere(downTime = 0, shownAt = 1000))
    }

    @Test
    fun `the touch key and unknown keys are no moves`() {
        assertEquals(emptyList<Move>(), press(KeyEvent.KEYCODE_NOTIFICATION, 0) + press(KeyEvent.KEYCODE_A, 0))
    }
}
