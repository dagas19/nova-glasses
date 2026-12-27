package io.github.dagas19.glasses

import io.github.dagas19.glasses.core.fake.FixedClock
import io.github.dagas19.glasses.power.Hold
import io.github.dagas19.glasses.power.LockKind
import io.github.dagas19.glasses.power.Power
import io.github.dagas19.glasses.power.SystemLock
import io.github.dagas19.glasses.speaker.OwnVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class SmallPartsTest {
    private val clock = FixedClock()
    private val later = FakeLater(clock)
    private val held = mutableListOf<Hold>()
    private val power = Power(later, clock) { hold ->
        object : SystemLock {
            override fun take() {
                held += hold
            }

            override fun release() {
                held -= hold
            }
        }
    }

    @Test
    fun `B2 every lock goes by itself when its time is over`() {
        for (hold in Hold.entries) {
            power.take(hold)
            assertEquals(listOf(hold), held)
            later.pass(hold.limitMs)
            assertTrue("$hold", held.isEmpty())
        }
    }

    @Test
    fun `B2 taking a lock again holds it once, and dropping it twice is no harm`() {
        power.take(Hold.SOUND)
        later.pass(1_000)
        power.take(Hold.SOUND)
        assertEquals(1, held.size)
        later.pass(500)
        assertEquals(1_500L, power.heldMs(LockKind.WIFI))
        repeat(2) { power.drop(Hold.SOUND) }
        assertTrue(held.isEmpty())
        assertTrue("no timer is left", later.waiting.isEmpty())
        later.pass(500)
        assertEquals(1_500L, power.heldMs(LockKind.WIFI))
        assertEquals(0L, power.heldMs(LockKind.WAKE))
    }

    /** The glasses upright, turned to the right by [degrees]. */
    private fun turned(degrees: Double): Float {
        val half = Math.toRadians(-degrees) / 2
        val up = sqrt(0.5)
        // First stand up (90 degrees around x), then turn around the axis that points to the sky.
        return yawOf(
            (cos(half) * up).toFloat(), (sin(half) * up).toFloat(),
            (sin(half) * up).toFloat(), (cos(half) * up).toFloat(),
        )
    }

    @Test
    fun `the yaw grows when the head turns to the right`() {
        for (degrees in listOf(-90.0, 0.0, 30.0, 170.0)) assertEquals(degrees, turned(degrees).toDouble(), 0.01)
    }

    @Test
    fun `what the microphone hears while Nova speaks and 300 ms after is her own voice`() {
        val voice = OwnVoice()
        assertFalse(voice.covers(0))
        voice.begins()
        assertTrue(voice.covers(5_000))
        voice.ends(6_000)
        assertTrue(voice.covers(6_299))
        assertFalse(voice.covers(6_300))
    }

    @Test
    fun `the glasses count as worn until the system says something else`() {
        val state = WornState()
        assertTrue(state.now("take", null))
        assertFalse(state.now("take", "0"))
        assertFalse(state.now("leg", 1))
        assertTrue(state.now("take", 1))
        assertFalse(state.now("leg", "0"))
    }

    @Test
    fun `S6 a crash note holds types and places, never words`() {
        val text = crashText(IllegalStateException("kumusta ka", IllegalArgumentException("secret words")))
        assertTrue(text.contains("java.lang.IllegalStateException"))
        assertTrue(text.contains("java.lang.IllegalArgumentException"))
        assertTrue(text.contains("SmallPartsTest"))
        assertFalse(text.contains("kumusta") || text.contains("secret"))
    }

    @Test
    fun `the pairing values are read, and without a key there is no pairing`() {
        val pairing = pairingOf("192.0.2.1, desk.example", "8443", "abc=", "g1", "k")
        assertEquals(listOf("192.0.2.1", "desk.example"), pairing?.addresses)
        assertEquals(8443, pairing?.port)
        assertNull(pairingOf("", "", "", "", ""))
    }
}
