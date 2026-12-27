package io.github.dagas19.glasses.hub.call

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Asks the real voice of this computer. */
class MacVoiceTest {
    @Before
    fun onlyOnAMac() = assumeTrue(MacVoice.isHere())

    private fun samples(text: String): ShortArray {
        val sound = CompletableFuture<ShortArray>()
        MacVoice().say(text, sound::complete)
        return sound.get(25, TimeUnit.SECONDS)
    }

    @Test
    fun `a sentence becomes sound, and nothing in it is an order`() {
        val sound = samples("-v It is [[slnc 9000]] noon.")
        assertTrue("${sound.size}", sound.size in 16_000..16_000 * 8)
        assertTrue(sound.any { it > 1_000 })
    }

    @Test
    fun `a sentence that was cancelled ends too`() {
        val sound = CompletableFuture<ShortArray>()
        MacVoice().say("It is noon. ".repeat(200), sound::complete).cancel()
        assertTrue(sound.get(25, TimeUnit.SECONDS).isEmpty())
    }
}
