package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Clear
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Patch
import io.github.dagas19.glasses.core.wire.Ping
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Who
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class OutboxTest {
    private val outbox = Outbox()

    private fun line(id: Int, dst: String) = Line(id, 1, "", dst, 100, true)
    private fun patch(vararg set: Pair<String, Int>) =
        Patch("card-7", JsonObject(set.associate { (name, value) -> name to JsonPrimitive(value) }))

    private fun left(vararg messages: ToGlasses): List<ToGlasses> {
        messages.forEach(outbox::add)
        return generateSequence(outbox::next).toList()
    }

    @Test
    fun `only the newest of each line waits, after what it needs`() {
        val who = Who(emptyList())
        assertEquals(
            listOf(line(2, "Yes"), who, line(1, "Hello there")),
            left(line(1, "Hello"), line(2, "Yes"), who, line(1, "Hello there")),
        )
    }

    @Test
    fun `patches of one card become one, and no field gets lost`() {
        assertEquals(
            listOf(Ping(1), patch("progress" to 2, "color" to 5)),
            left(patch("progress" to 1, "color" to 5), Ping(1), patch("progress" to 2)),
        )
    }

    @Test
    fun `a patch never reaches a later card with the same id`() {
        val card = Put(Card("card-7", "text", priority = "normal", ttl = 60))
        assertEquals(listOf(card), left(patch("progress" to 1), card))
        assertEquals(listOf(Clear("card-7"), card), left(patch("progress" to 1), Clear("card-7"), card))
    }

    @Test
    fun `a Bye is the last one and does not wait for the others`() {
        assertEquals(listOf(Bye("replaced")), left(line(1, "Hello"), Bye("replaced"), line(2, "Yes")))
    }
}
