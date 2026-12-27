package io.github.dagas19.glasses

import io.github.dagas19.glasses.core.fake.FixedClock
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.mic.Ear
import io.github.dagas19.glasses.mic.MicWay
import io.github.dagas19.glasses.mic.PIECE_MS
import io.github.dagas19.glasses.mic.SoundPath
import io.github.dagas19.glasses.mic.heardAt
import io.github.dagas19.glasses.mic.micWays
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EarTest {
    private val clock = FixedClock(5_000)
    private val out = FakeEarOut()
    private val mic8 = micWays.first()

    private lateinit var ear: Ear

    /** The ear runs in place, so the fake microphone itself says when to stop. */
    private fun listen(stopAfterMs: Long, sound: (MicWay, Long) -> ShortArray?): FakeRecorders {
        val end = clock.now + stopAfterMs
        val recorders = FakeRecorders(clock) { way, atMs ->
            if (atMs >= end) ear.close()
            sound(way, atMs)
        }
        ear = Ear(recorders, { it.run() }, clock, out)
        return recorders
    }

    private fun room(way: MicWay) = flat(way) { 20 }

    private fun voice(way: MicWay) = flat(way) { 2000 }

    @Test
    fun `the ways to open the microphone come in the agreed order`() {
        assertEquals(listOf("mic8", "mic4", "mic1", "mic1-48k"), micWays.map { it.name })
        assertEquals(listOf(8, 4, 1, 1), micWays.map { it.channels })
    }

    @Test
    fun `the first way with sound is used, and no other is tried`() {
        val recorders = listen(400) { way, _ -> room(way) }
        ear.open()
        assertEquals(listOf("mic8"), recorders.tried)
        assertEquals(listOf(true to null, false to null), out.states)
        assertEquals("\"mic8\"", out.logs.single()["way"].toString())
    }

    @Test
    fun `a refused way and one with only zeros are passed over`() {
        val recorders = listen(3_000) { way, _ -> if (way.name == "mic4") flat(way) { 0 } else room(way) }
        recorders.refuse += "mic8"
        ear.open()
        assertEquals(listOf("mic8", "mic4", "mic1"), recorders.tried)
        assertEquals(listOf("mic8: not opened", "mic4: no sound").toString(), refused())
        assertEquals("one recorder at a time", 1, recorders.openMost)
    }

    @Test
    fun `sound in the cleaned channels only does not count`() {
        val recorders = listen(3_000) { way, _ -> flat(way) { if (it < 2) 500 else 0 } }
        ear.open()
        assertEquals(listOf("mic8", "mic4", "mic1"), recorders.tried)
    }

    @Test
    fun `no sound anywhere says so and lets everything go`() {
        val recorders = listen(60_000) { way, _ -> if (way.name == "mic1") null else flat(way) { 0 } }
        ear.open()
        assertEquals(4, recorders.tried.size)
        assertEquals(0, recorders.openNow)
        assertEquals(listOf(true to null, false to Ear.NO_SOUND), out.states)
        assertTrue(out.sounds.isEmpty())
    }

    @Test
    fun `a microphone that dies is told and let go`() {
        val recorders = listen(60_000) { way, atMs -> if (atMs < 6_000) room(way) else null }
        ear.open()
        assertEquals(0, recorders.openNow)
        assertEquals(false to Ear.STOPPED, out.states.last())
    }

    @Test
    fun `a microphone that another app took is let go, a silent room is not`() {
        val silent = listen(10_000) { way, atMs -> if (atMs < 6_000) room(way) else flat(way) { 0 } }
        ear.open()
        assertEquals(false to null, out.states.last())
        assertEquals(0, silent.openNow)

        val taken = listen(60_000) { way, _ -> if (clock.now < 16_000) room(way) else flat(way) { 0 } }
        taken.silenced = true
        ear.open()
        assertEquals(false to Ear.STOPPED, out.states.last())
        assertEquals(0, taken.openNow)
        assertTrue("soon after 16 s, not ${clock.now}", clock.now in 17_000..20_000)
    }

    @Test
    fun `B1 the microphone is closed and released at every way out`() {
        val recorders = listen(400) { way, _ -> room(way) }
        repeat(3) { ear.open() }
        assertEquals(0, recorders.openNow)
        assertEquals(1, recorders.openMost)

        val broken = listen(60_000) { _, _ -> error("read error -6") }
        ear.open()
        assertEquals(0, broken.openNow)
        assertEquals(false to Ear.STOPPED, out.states.last())
    }

    @Test
    fun `the hub gets the average of the four microphones and the finder each of them`() {
        SoundPath(mic8, 0, out).piece(flat(mic8) { if (it in 2..5) it * 100 else 9000 }, 0)
        val (atMs, pcm) = out.sounds.single()
        assertEquals(0L, atMs)
        assertArrayEquals(ShortArray(640) { 350 }, pcm)
        assertEquals(listOf(200, 300, 400, 500), out.raws.single().map { it[0].toInt() })
        assertEquals(listOf(640, 640, 640, 640), out.raws.single().map { it.size })
    }

    @Test
    fun `one microphone at 48 kHz comes out at 16 kHz and tells no direction`() {
        val way = micWays.last()
        SoundPath(way, 0, out).piece(ShortArray(way.pieceSize) { (it / 3 * 3 + it % 3).toShort() }, 0)
        assertArrayEquals(ShortArray(640) { (it * 3 + 1).toShort() }, out.sounds.single().second)
        assertTrue(out.raws.isEmpty())
    }

    @Test
    fun `B7 after 2 s without a voice nothing is sent, and the last half second is kept ready`() {
        val recorders = listen(12_000) { way, atMs -> if (atMs in 6_000..6_999 || atMs >= 15_000) voice(way) else room(way) }
        ear.open()
        val times = out.sounds.map { it.first }

        val gapStart = times.zipWithNext().single { (a, b) -> b - a > PIECE_MS }
        assertEquals("2 s after the voice", 7_000 + 2_000L, gapStart.first + PIECE_MS)
        assertTrue("half a second before the voice", 15_000 - gapStart.second in 480..540)
        assertEquals("each piece once, in order", times.distinct().sorted(), times)
        assertEquals(List(10) { Quiet(7_000, 200 * (it + 1)) }, out.quiets)
        assertEquals(0, recorders.openNow)
    }

    @Test
    fun `B7 after 2 minutes without a voice the microphone closes and says why`() {
        val recorders = listen(600_000) { way, _ -> room(way) }
        ear.open()
        assertEquals(0, recorders.openNow)
        assertEquals(false to Ear.QUIET, out.states.last())
        assertEquals(125_000.0, clock.now.toDouble(), 100.0)
    }

    @Test
    fun `a louder room is taken for a voice only for a while`() {
        listen(100_000) { way, atMs -> flat(way) { if (atMs < 10_000) 20 else 80 } }
        ear.open()
        assertTrue(out.sounds.last().first in 12_000..32_000)
    }

    @Test
    fun `the time of a piece is counted from the system's time stamp`() {
        // Frame 16,000 was heard at 10.5 s, so frame 640 was heard 0.96 s before.
        assertEquals(9_540L, heardAt(640, 16_000, 10_500_000_000L, 16_000))
        assertEquals(10_540L, heardAt(16_640, 16_000, 10_500_000_000L, 16_000))
    }

    private fun refused() = out.logs.single()["refused"].toString().replace("\"", "").replace(",", ", ")
}
