package io.github.dagas19.glasses.hub.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnThisComputerTest {
    @Test
    fun `S5 only this computer is let in, by its own name and from its own page`() {
        val host = "127.0.0.1:8480"
        assertTrue(isFromHere("127.0.0.1", host, null))
        assertTrue(isFromHere("0:0:0:0:0:0:0:1", "[::1]:8480", "http://[::1]:8480"))
        assertTrue(isFromHere("127.0.0.1", "localhost:8480", "http://localhost:8480"))

        assertFalse(isFromHere("192.168.1.20", host, null))
        assertFalse(isFromHere("fe80:0:0:0:0:0:0:1", host, null))
        assertFalse(isFromHere("127.0.0.1", null, null))
        assertFalse(isFromHere("127.0.0.1", "127.0.0.1.evil.example", null))
        assertFalse(isFromHere("127.0.0.1", host, "http://127.0.0.1:3000"))
        assertFalse(isFromHere("127.0.0.1", host, "null"))
    }
}
