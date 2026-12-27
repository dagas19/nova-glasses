package io.github.dagas19.glasses.net.engine.soniox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeTableTest {
    private val times = TimeTable()

    private fun soundFrom(atMs: Long, pieces: Int) = repeat(pieces) { times.sound(640, atMs + it * 40) }

    @Test
    fun `a pause and a lost piece move the engine's clock`() {
        soundFrom(5_000, pieces = 25)
        soundFrom(9_000, pieces = 25)
        soundFrom(10_040, pieces = 25)

        assertEquals(5_300L, times.start(300))
        assertEquals(9_500L, times.start(1_500))
        assertEquals(10_140L, times.start(2_100))
    }

    @Test
    fun `on the edge of a pause a word ends before it and starts after it`() {
        soundFrom(5_000, pieces = 25)
        soundFrom(9_000, pieces = 25)

        assertEquals(6_000L, times.end(1_000))
        assertEquals(9_000L, times.start(1_000))
    }

    @Test
    fun `an uneven time stamp is no pause`() {
        times.sound(640, 5_000)
        times.sound(640, 5_052)
        times.sound(640, 5_080)

        assertEquals(5_100L, times.start(100))
        assertEquals(5_000L, times.end(0))
    }

    @Test
    fun `without sound there is no time`() {
        assertNull(times.start(0))
        assertNull(times.end(40))
    }
}
