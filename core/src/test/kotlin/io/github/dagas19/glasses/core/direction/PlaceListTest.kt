package io.github.dagas19.glasses.core.direction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class PlaceListTest {
    private val places = PlaceList()

    private fun voiceAt(side: Float) = FloatArray(SIDES) { max(0f, 0.3f - 0.02f * abs(wrap(sideOf(it) - side))) }

    private fun say(side: Float, windows: Int, voice: Boolean = true): Int {
        var speaker = -1
        repeat(windows) { speaker = places.hear(voiceAt(side), voice) }
        return speaker
    }

    @Test
    fun `a new place needs 240 ms from the same side`() {
        assertEquals(-1, say(40f, 11))
        assertEquals(0, say(40f, 1))
        assertEquals(40f, places.angle(0), 1f)
    }

    @Test
    fun `without a voice nothing is found`() {
        assertEquals(-1, say(40f, 100, voice = false))
        assertEquals(0, places.count)
    }

    @Test
    fun `a slow drift of the gyroscope makes no new people`() {
        val seats = listOf(-60f, 0f, 60f)
        var drift = 0f
        repeat(60) { turn ->
            repeat(100) {
                drift += 10f / 60 / 50
                places.hear(voiceAt(wrap(seats[turn % 3] + drift)), true)
            }
        }
        assertEquals(3, places.count)
        assertEquals(20f, drift, 0.1f)
        seats.forEachIndexed { i, seat -> assertTrue(abs(wrap(places.angle(i) - seat - drift)) < 4) }
    }

    @Test
    fun `who walks while he talks takes his place along, and only his`() {
        say(-60f, 100)
        say(40f, 100)
        say(0f, 50)
        var side = 0f
        repeat(400) {
            side += 90f / 400
            assertEquals(2, places.hear(voiceAt(side), true))
        }
        assertEquals(3, places.count)
        assertEquals(-60f, places.angle(0), 3f)
        assertEquals(40f, places.angle(1), 3f)
        assertEquals(90f, places.angle(2), 6f)
    }

    @Test
    fun `a jump is not a walk`() {
        say(-60f, 100)
        say(-20f, 100)
        repeat(10) {
            say(-60f, 15)
            say(-20f, 15)
        }
        assertEquals(2, places.count)
        assertEquals(-60f, places.angle(0), 2f)
        assertEquals(-20f, places.angle(1), 2f)
    }

    @Test
    fun `behind the head the circle closes`() {
        say(178f, 20)
        assertEquals(0, say(-176f, 50))
        assertEquals(1, places.count)
    }

    @Test
    fun `with a full list the place not heard for the longest time goes`() {
        for (i in 0 until 13) say(wrap(-170f + 26 * i), 40)
        assertEquals(12, places.count)
        assertEquals(13, places.id(0))
        assertEquals(2, places.id(1))
    }
}
