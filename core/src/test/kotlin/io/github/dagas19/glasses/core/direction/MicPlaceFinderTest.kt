package io.github.dagas19.glasses.core.direction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import kotlin.math.abs

class MicPlaceFinderTest {
    private val voices = listOf("quiet", "cafe-10db", "cafe-5db")

    @Test
    fun `as good as the Python model, within 2 points, and three people`() = voices.forEach { name ->
        val clip = Clip.read(name)
        val heard = Heard(clip)
        val model = clip.model
        println("$name: ${heard.people} people (model ${model.people}), near ${heard.near} (model ${model.near}), right person ${heard.right} (model ${model.right}), tagged ${heard.tagged}")
        assertTrue("$name: near ${heard.near}", heard.near >= model.near!! - 0.02f)
        assertTrue("$name: right ${heard.right}", heard.right >= model.right!! - 0.02f)
        assertEquals(name, 3, heard.people)
    }

    @Test
    fun `noise alone makes no people`() {
        assertEquals(emptyList<PlaceTag>(), Heard(Clip.read("noise-alone")).tags)
    }

    @Test
    fun `a microphone that gives zeros first does not turn noise into people`() {
        val noise = Clip.read("noise-alone")
        val late = Array(4) { ShortArray(16_000) + noise.channels[it] }
        assertEquals(emptyList<PlaceTag>(), Heard(noise.with(late)).tags)
    }

    @Test
    fun `tags follow each other without a hole while somebody speaks, and one empty tag ends them`() {
        val quiet = Clip.read("quiet")
        val pause = Clip.read("noise-alone").channels.map { mic -> ShortArray(32_000) { (mic[it] / 200).toShort() } }
        val tags = Heard(quiet.with(Array(4) { quiet.channels[it] + pause[it] })).tags
        for ((a, b) in tags.zipWithNext()) {
            if (a.place.now != null) assertEquals(a.place.at + a.place.ms, b.place.at)
            assertFalse(a.place.now == null && b.place.now == null)
        }
        assertTrue(tags.all { it.place.ms in 20..100 && !it.place.own })

        val end = tags.last()
        assertNull(end.place.now)
        assertNull(end.turn)
        assertTrue(end.place.share.isEmpty())
    }

    @Test
    fun `a new place is sent at once`() {
        val clip = Clip.read("quiet")
        val heard = Heard(clip)
        val first = clip.truth.sideEach20Ms.indexOfFirst { it != null } * 20 + START_MS
        val wait = heard.takenAt.first() - first
        println("first tag $wait ms after the first voice")
        assertTrue("$wait ms", wait <= 400)
        assertTrue(heard.tags.any { it.place.ms < 100 })
    }

    @Test
    fun `the arrow points at the voice while the head turns`() {
        val clip = Clip.read("quiet")
        val heard = Heard(clip)
        val good = heard.tags.filter { it.place.now != null }.mapNotNull { tag ->
            val end = tag.place.at + tag.place.ms - START_MS
            val side = clip.truth.sideEach20Ms.getOrNull(((end - 42) / 20).toInt()) ?: return@mapNotNull null
            abs(wrap(side - clip.truth.yawAt(end) - tag.turn!!)) <= 25
        }
        assertTrue("${good.count { it }} of ${good.size}", good.count { it } >= 0.8 * good.size)
    }

    @Test
    fun `somebody walks past while he talks and stays one person, the others keep their places`() {
        val heard = Heard(Clip.read("walk"))
        fun speaker(fromMs: Long, toMs: Long) = heard.tags.map { it.place }
            .filter { it.at in START_MS + fromMs until START_MS + toMs && it.now != null }
            .groupingBy { it.now }.eachCount().maxByOrNull { it.value }?.key

        assertEquals(3, heard.people)
        val walks = listOf(3_000L to 4_500L, 4_500L to 6_000L, 6_000L to 7_400L).map { (from, to) -> speaker(from, to) }
        assertEquals(1, walks.distinct().size)
        assertEquals(speaker(1_400, 2_400), speaker(7_700, 8_500))
        assertEquals(3, setOf(speaker(300, 1_300), speaker(1_400, 2_400), walks.first()).size)
    }

    @Test
    fun `three microphones find the same people`() = voices.dropLast(1).forEach { name ->
        val heard = Heard(Clip.read(name).only(0, 1, 2))
        println("$name with 3 microphones: near ${heard.near}, right person ${heard.right}")
        assertEquals(name, 3, heard.people)
        assertTrue("$name: near ${heard.near}", heard.near >= 0.85f)
    }

    @Test
    fun `two microphones say left, middle or right, never behind`() = leftMiddleRight(2, 3)

    @Test
    fun `three microphones in the front say left, middle or right, never behind`() = leftMiddleRight(0, 2, 3)

    private fun leftMiddleRight(vararg mics: Int) {
        val clip = Clip.read("quiet").only(*mics)
        val heard = Heard(clip)
        val turns = heard.tags.mapNotNull { it.turn }
        assertTrue("$turns", turns.all { it == -90f || it == 0f || it == 90f })

        val wrongWay = heard.tags.filter { it.place.now != null }.count { tag ->
            val end = tag.place.at + tag.place.ms - START_MS
            val side = clip.truth.sideEach20Ms.getOrNull(((end - 42) / 20).toInt())
            side != null && wrap(side - clip.truth.yawAt(end)) * tag.turn!! < 0
        }
        println("${mics.size} microphones: ${heard.people} people, $wrongWay of ${turns.size} tags to the wrong hand")
        assertEquals(3, heard.people)
        assertTrue("$wrongWay of ${turns.size}", wrongWay <= 0.15 * turns.size)
    }

    @Test
    fun `one microphone is refused, and so is sound from another number of them`() {
        assertThrows(IllegalArgumentException::class.java) { MicPlaceFinder(listOf(MicPlace(0f, 0f, 0f))) }
        val finder = MicPlaceFinder(Clip.read("quiet").mics)
        assertThrows(IllegalArgumentException::class.java) { finder.sound(Array(2) { ShortArray(640) }, 0) }
    }

    @Test
    fun `after a break in the sound the times are right and the people are kept`() {
        val clip = Clip.read("quiet")
        val finder = MicPlaceFinder(clip.mics)
        fun play(atMs: Long): List<PlaceTag> {
            for (piece in 0 until clip.channels[0].size / 640) {
                val at = piece * 40L
                finder.head(clip.truth.yawAt(at), atMs + at)
                finder.sound(Array(4) { clip.channels[it].copyOfRange(piece * 640, (piece + 1) * 640) }, atMs + at)
            }
            return finder.take()
        }
        val before = play(0)
        val after = play(100_000)
        assertTrue(before.all { it.place.at < 6_000 })
        assertTrue(after.all { it.place.at >= 5_000 && it.place.ms <= 100 })
        assertEquals(before.mapNotNull { it.place.now }.toSet(), after.mapNotNull { it.place.now }.toSet())
    }

    @Test
    fun `B8 a minute of sound takes less than 5 percent of a minute`() {
        val clip = Clip.read("cafe-10db")
        val pieces = List(clip.channels[0].size / 640) { p -> Array(4) { clip.channels[it].copyOfRange(p * 640, (p + 1) * 640) } }
        val finder = MicPlaceFinder(clip.mics)
        val start = System.nanoTime()
        for (n in 0 until 1_500) finder.sound(pieces[n % pieces.size], n * 40L)
        val ms = (System.nanoTime() - start) / 1_000_000
        println("60 s of sound took $ms ms, ${ms / 600.0} % of real time")
        assertTrue("$ms ms", ms < 3_000)
    }

    @Test
    fun `no memory is asked for while nobody speaks`() {
        val noise = Clip.read("noise-alone")
        val pieces = List(100) { p -> Array(4) { noise.channels[it].copyOfRange(p * 640, (p + 1) * 640) } }
        val finder = MicPlaceFinder(noise.mics)
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val me = Thread.currentThread().id
        var used = 0L
        for (round in 0 until 3) {
            val before = threads.getThreadAllocatedBytes(me)
            for (p in 0 until 100) {
                val at = (round * 100 + p) * 40L
                finder.head(0f, at)
                finder.sound(pieces[p], at)
            }
            used = threads.getThreadAllocatedBytes(me) - before
        }
        println("200 windows asked for $used bytes")
        assertTrue("$used bytes", used < 2_000)
    }
}
