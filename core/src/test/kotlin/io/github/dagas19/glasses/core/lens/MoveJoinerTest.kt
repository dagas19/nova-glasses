package io.github.dagas19.glasses.core.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val UP = 19
private const val DOWN = 20
private const val LEFT = 21
private const val RIGHT = 22
private const val ENTER = 66
private const val BACK_KEY = 4
private const val BLUE = 186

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
        assertEquals(listOf(Move.FORWARD), press(RIGHT, 0) + press(DOWN, 30))
    }

    @Test
    fun `a swipe back sends three keys but is one move`() {
        assertEquals(listOf(Move.BACK), press(LEFT, 0) + press(LEFT, 150) + press(UP, 150))
    }

    @Test
    fun `two back keys are one double tap, and a later one is new`() {
        val moves = press(BACK_KEY, 0) + press(BACK_KEY, 100) + press(BACK_KEY, 600)
        assertEquals(listOf(Move.DOUBLE_TAP, Move.DOUBLE_TAP), moves)
    }

    @Test
    fun `different moves close together both count`() {
        assertEquals(listOf(Move.FORWARD, Move.TAP), press(RIGHT, 0) + press(ENTER, 20))
    }

    @Test
    fun `a key held for long is one move`() {
        val moves = (0..20).mapNotNull { joiner.key(BLUE, true, 1000L + it * 400) }
        assertEquals(listOf(Move.LONG_PRESS), moves)
    }

    @Test
    fun `an up without a down still counts`() {
        assertEquals(Move.TAP, joiner.key(ENTER, false, 1000))
    }

    @Test
    fun `a key from before our screen does not count, one without a time does`() {
        assertFalse(startedHere(downTime = 900, shownAt = 1000))
        assertTrue(startedHere(downTime = 1000, shownAt = 1000))
        assertTrue(startedHere(downTime = 0, shownAt = 1000))
    }

    @Test
    fun `the touch key and unknown keys are no moves`() {
        val touch = 83
        val letterA = 29
        assertEquals(emptyList<Move>(), press(touch, 0) + press(letterA, 0))
    }
}
