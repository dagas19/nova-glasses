package io.github.dagas19.glasses.net.line

import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.State
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WaitingTest {
    private val gaps = mutableListOf<Pair<Long, Long>>()
    private val waiting = Waiting { from, to -> gaps += from to to }

    private fun state(battery: Int) = State(true, battery, 30f, false)
    private fun log(at: Long) = Log(at, "key", JsonObject(emptyMap()))
    private fun sound(at: Long) = waiting.add(Frame.sound(0, at, ShortArray(640)))

    /** Messages as they are, sound as its time. */
    private fun left(): List<Any> = generateSequence(waiting::next).map {
        when (it) {
            is Waiting.Text -> it.message
            is Waiting.Sound -> it.frame.atMs
        }
    }.toList()

    @Test
    fun `all goes out in its order, the log last`() {
        waiting.connected()
        waiting.add(log(1))
        waiting.add(Listen(true))
        sound(0)
        sound(40)
        waiting.add(Listen(false))
        assertEquals(listOf(Listen(true), 0L, 40L, Listen(false), log(1)), left())
        assertEquals(emptyList<Any>(), gaps)
    }

    @Test
    fun `sound waits for 2 s at most, the oldest goes and makes one gap`() {
        waiting.connected()
        (0 until 60).forEach { sound(it * 40L) }
        assertEquals((10 until 60).map { it * 40L }, left())
        assertEquals(listOf(0L to 400L), gaps)
    }

    @Test
    fun `sound from before a drop is never sent, the whole time is one gap`() {
        waiting.connected()
        sound(0)
        sound(40)
        waiting.disconnected()
        sound(80)
        waiting.connected()
        sound(120)
        assertEquals(listOf(120L), left())
        assertEquals(listOf(0L to 120L), gaps)
    }

    @Test
    fun `without a connection only what is still true later is kept`() {
        waiting.connected()
        waiting.add(state(64))
        waiting.add(Listen(true))
        waiting.add(Got("card-7", "shown", 5))
        waiting.add(Answer("ask-7", "yes", "tap"))
        waiting.disconnected()
        waiting.add(Quiet(5, 200))
        waiting.add(Listen(false))
        waiting.add(state(63))
        waiting.add(log(9))
        waiting.connected()
        assertEquals(listOf(state(63), Listen(false), Got("card-7", "shown", 5), log(9)), left())
    }

    @Test
    fun `only the newest state waits, and the newest 200 log rows`() {
        waiting.connected()
        (1..3).forEach { waiting.add(state(it)) }
        (1L..250).forEach { waiting.add(log(it)) }
        assertEquals(listOf(state(3)) + (51L..250).map(::log), left())
    }
}
