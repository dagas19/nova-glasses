package io.github.dagas19.glasses.hub.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AddressGuardTest {
    /** Everything that is shown, piece by piece. */
    private fun shown(pieces: List<String>): String {
        val guard = AddressGuard()
        return pieces.joinToString("", transform = guard::add) + guard.end()
    }

    private val addresses = listOf(
        "ann.lee@example.com",
        "ann.lee @ example.com",
        "ann.lee@ example.com",
        "ann.lee @example.com",
        "ann at example dot com",
        "ann dot lee at example dot co dot uk",
        "Ann underscore Lee At Example Dot Com",
        "a n n at example dot com",
        "a, n, n, at sign example dot com",
        "ann (at) example (dot) com",
        "ann [at] example.com",
        "ann at gmail.com",
    )

    @Test
    fun `an address is hidden wherever the pieces split it`() {
        for (address in addresses) {
            val text = "You are signed in as $address. Is that all?"
            val hidden = "You are signed in as [hidden]. Is that all?"
            for (split in 0..text.length) {
                assertEquals("$address at $split", hidden, shown(listOf(text.take(split), text.drop(split))))
            }
            assertEquals(address, hidden, shown(text.map(Char::toString)))
            assertEquals(address, "It is [hidden]", shown("It is $address".chunked(3)))
        }
    }

    @Test
    fun `no part of an address ever goes out`() {
        for (address in addresses) {
            val guard = AddressGuard()
            val soFar = "It is $address and".map { guard.add("$it") }.joinToString("")
            assertFalse("$address: $soFar", soFar.contains("ann", ignoreCase = true) || "xample" in soFar)
        }
    }

    @Test
    fun `websites are no addresses`() {
        val text = "You can book it at example.com or at example.org/menu. The news is at news.example.com today."
        assertEquals(text, shown(text.map(Char::toString)))
    }

    @Test
    fun `other words come through as they are, a few words late`() {
        val text = "Meet me at noon. The bus leaves at 5 p.m. in Oslo, at 2.5 dollars.\nLook at the dot. It is a dot on the map at home!"
        assertEquals(text, shown(text.map(Char::toString)))

        val guard = AddressGuard()
        assertEquals("It ", guard.add("It is noon"))
        assertEquals("is noon in ", guard.add(" in Oslo to"))
        assertEquals("Oslo ", guard.add("day. A"))
        assertEquals("today. A", guard.end())
    }
}
