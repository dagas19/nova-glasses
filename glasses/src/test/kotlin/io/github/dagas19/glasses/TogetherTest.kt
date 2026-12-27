package io.github.dagas19.glasses

import io.github.dagas19.glasses.mic.Together
import org.junit.Assert.assertEquals
import org.junit.Test

class TogetherTest {
    private val sent = mutableListOf<Pair<Long, List<Short>>>()
    private val together = Together { pcm, atMs -> sent += atMs to pcm.toList() }

    private fun add(value: Int, atMs: Long) = together.add(shortArrayOf(value.toShort()), atMs)

    @Test
    fun `one by one, nothing waits`() {
        add(1, 0)
        add(2, 40)
        assertEquals(listOf(0L to listOf<Short>(1), 40L to listOf<Short>(2)), sent)
    }

    @Test
    fun `pieces go out joined, with the time of the first one`() {
        together.pieces = 3
        add(1, 1_000)
        add(2, 1_040)
        assertEquals(0, sent.size)
        add(3, 1_081)
        assertEquals(listOf(1_000L to listOf<Short>(1, 2, 3)), sent)
    }

    @Test
    fun `a flush sends what waits, once`() {
        together.pieces = 3
        add(1, 0)
        repeat(2) { together.flush() }
        assertEquals(listOf(0L to listOf<Short>(1)), sent)
    }

    @Test
    fun `sound after a hole starts anew`() {
        together.pieces = 3
        add(1, 0)
        add(2, 900)
        add(3, 940)
        add(4, 980)
        assertEquals(listOf(0L to listOf<Short>(1), 900L to listOf<Short>(2, 3, 4)), sent)
    }
}
