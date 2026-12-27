package io.github.dagas19.glasses.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathsTest {
    private fun levels(channels: Int, rate: Int, vararg samples: Int) = Levels(channels, rate).apply {
        add(ShortArray(samples.size) { samples[it].toShort() }, samples.size)
    }

    @Test
    fun `levels are kept apart per channel`() {
        val levels = levels(2, 16000, 0, 16384, 0, -16384, 0, 16384, 8192, -16384)
        assertEquals(0.25, levels.peak(0), 0.0)
        assertEquals(0.5, levels.peak(1), 0.0)
        assertEquals(0.125, levels.rms(0), 1e-9)
        assertEquals(0.5, levels.rms(1), 1e-9)
        assertEquals(0.75, levels.zeroShare(0), 0.0)
        assertEquals(0.0, levels.zeroShare(1), 0.0)
    }

    @Test
    fun `the loudest negative sample is full scale`() {
        assertEquals(1.0, levels(1, 16000, -32768).peak(0), 0.0)
    }

    @Test
    fun `a read that ends inside a frame does not mix channels`() {
        val levels = Levels(2, 16000)
        levels.add(shortArrayOf(1, 100, 1), 3)
        levels.add(shortArrayOf(100, 1, 100), 3)
        assertEquals(1 / 32768.0, levels.peak(0), 0.0)
        assertEquals(100 / 32768.0, levels.rms(1), 1e-9)
        assertEquals(3, levels.frames)
    }

    @Test
    fun `only the read part of the buffer counts`() {
        val levels = Levels(1, 16000)
        levels.add(shortArrayOf(0, 0, 9, 9), 2)
        assertFalse(levels.hasSound)
        assertEquals(2, levels.frames)
    }

    @Test
    fun `first sound is counted in frames, over several reads`() {
        val levels = Levels(8, 16000)
        levels.add(ShortArray(8 * 160), 8 * 160)
        levels.add(ShortArray(8 * 16).also { it[13] = 1 }, 8 * 16)
        assertEquals(10L, levels.firstNonZeroMs())
        assertEquals(500L, levels(1, 2, 0, 1).firstNonZeroMs())
    }

    @Test
    fun `silence and nothing at all have no first sound and no decibels`() {
        assertNull(levels(1, 16000, 0, 0).firstNonZeroMs())
        assertEquals(1.0, Levels(1, 16000).zeroShare(0), 0.0)
        assertEquals(0.0, Levels(1, 16000).rms(0), 0.0)
        assertNull(Levels.decibel(0.0))
        assertEquals(-20.0, Levels.decibel(0.1)!!, 1e-9)
    }

    @Test
    fun `real sound needs one channel that is alive and loud enough`() {
        assertTrue(levels(2, 16000, 0, 100, 0, -100).hasRealSound)
        assertFalse("too quiet", levels(1, 16000, 60, -60).hasRealSound)
        assertFalse("one stray click", levels(1, 16000, 0, 0, 0, 9000).hasRealSound)
        assertFalse("alive and loud, but not the same channel", levels(2, 16000, 1, 0, 1, 0, 1, 9000).hasRealSound)
        assertFalse("nothing read", Levels(1, 16000).hasRealSound)
    }

    private fun beats(vararg seconds: Int, pid: Int = 1) = seconds.map { Beat(it * 1000L, 50_000L + it * 1000, pid) }

    @Test
    fun `a steady beat has no gaps`() {
        assertEquals(emptyList<Gap>(), findGaps(beats(1, 2, 3, 5)))
        assertEquals(emptyList<Gap>(), findGaps(emptyList()))
    }

    @Test
    fun `a pause is found with its start and length`() {
        val beats = beats(1, 2, 62, 63)
        assertEquals(listOf(Gap(beats[1], 60_000, GapKind.PAUSED)), findGaps(beats))
    }

    @Test
    fun `a new process is a kill even if it is quick`() {
        val gap = findGaps(beats(1, 2) + beats(3, 4, pid = 2)).single()
        assertEquals(GapKind.KILLED, gap.kind)
        assertEquals(1000, gap.ms)
    }

    @Test
    fun `after a reboot the clock gives the length`() {
        val gap = findGaps(listOf(Beat(900_000, 1_000_000, 1), Beat(20_000, 1_090_000, 1))).single()
        assertEquals(Gap(Beat(900_000, 1_000_000, 1), 90_000, GapKind.REBOOT), gap)
    }

    @Test
    fun `a clock that jumps does not make a gap`() {
        assertEquals(emptyList<Gap>(), findGaps(listOf(Beat(1000, 5000, 1), Beat(2000, 9_000_000, 1))))
    }
}
