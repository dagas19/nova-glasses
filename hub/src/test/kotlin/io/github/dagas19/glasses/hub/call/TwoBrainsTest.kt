package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.hub.call.BrainEvent.Busy
import io.github.dagas19.glasses.hub.call.BrainEvent.Done
import io.github.dagas19.glasses.hub.call.BrainEvent.Failed
import io.github.dagas19.glasses.hub.call.BrainEvent.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoBrainsTest {
    private val worker = TestWorker()
    private val quick = FakeBrain()
    private val strong = FakeBrain()
    private val events = mutableListOf<BrainEvent>()
    private val brain = TwoBrains(worker, quick, strong)
    private val thinking = Busy(TwoBrains.THINKING)

    private fun ask(request: String = "Plan my day.") {
        brain.ask(request) { events += it }
        worker.settle()
    }

    private fun FakeBrain.says(vararg what: BrainEvent) {
        what.forEach(out)
        worker.settle()
    }

    @Test
    fun `an easy question is answered by the quick brain alone`() {
        brain.getReady()
        ask("What time is it?")
        quick.says(Busy("Searching."), Words("It is "), Words("noon."), Done)
        assertEquals(listOf("What time is it?"), quick.asked)
        assertEquals(listOf(Busy("Searching."), Words("It is "), Words("noon."), Done), events)
        assertEquals(1, quick.ready)
        assertTrue(strong.asked.isEmpty() && strong.ready == 0)
    }

    @Test
    fun `a hard question goes to the strong brain, also when the mark comes in pieces`() {
        ask()
        listOf("\n", "TH", "INK", ": Plan a day", " in Oslo.\n").forEach { quick.says(Words(it)) }
        assertEquals(listOf(thinking), events)
        assertTrue(strong.asked.isEmpty())

        quick.says(Done)
        assertEquals(listOf("Plan a day in Oslo."), strong.asked)
        strong.says(Busy("Searching."), Words("Start early."), Done)
        assertEquals(listOf(thinking, Busy("Searching."), Words("Start early."), Done), events)
    }

    @Test
    fun `words that only begin like the mark are an answer`() {
        ask()
        quick.says(Words("TH"))
        assertEquals(emptyList<BrainEvent>(), events)
        quick.says(Words("IS is noon."), Words(" THINK: no."), Done)
        assertEquals(listOf(Words("THIS is noon."), Words(" THINK: no."), Done), events)

        events.clear()
        ask()
        quick.says(Words("THINK"), Done)
        assertEquals(listOf(Words("THINK"), Done), events)
        assertTrue(strong.asked.isEmpty())
    }

    @Test
    fun `without a question behind the mark the strong brain gets the request itself`() {
        ask("Think hard about it.")
        quick.says(Words("THINK: "), Done)
        assertEquals(listOf("Think hard about it."), strong.asked)
    }

    @Test
    fun `a failure of either brain goes through`() {
        ask()
        quick.says(Failed("Too slow."))
        ask()
        quick.says(Words("THINK: Why?"), Done)
        strong.says(Failed("At the limit."))
        assertEquals(listOf(Failed("Too slow."), thinking, Failed("At the limit.")), events)
    }

    @Test
    fun `a stop also stops the strong brain, and nothing more comes`() {
        ask()
        quick.says(Words("THINK: Why?"), Done)
        strong.says(Words("Because"))
        brain.stop()
        worker.settle()
        assertEquals(1, strong.stops)
        strong.says(Words(" of the rain."), Done)
        assertEquals(listOf(thinking, Words("Because")), events)
    }

    @Test
    fun `after a stop of the quick brain the strong one is never asked`() {
        ask()
        quick.says(Words("THINK: Why?"))
        brain.stop()
        worker.settle()
        quick.says(Done)
        assertEquals(1, quick.stops)
        assertTrue(strong.asked.isEmpty())
    }

    @Test
    fun `a new request stops the strong brain, and nothing of the old one comes`() {
        ask()
        quick.says(Words("THINK: Why?"), Done)
        events.clear()
        ask("What time is it?")
        assertEquals(1, strong.stops)
        strong.says(Words("Because."), Done)
        quick.says(Words("Noon."), Done)
        assertEquals(listOf(Words("Noon."), Done), events)
    }

    @Test
    fun `the next request tells the quick brain what the strong one said, once`() {
        ask()
        quick.says(Words("THINK: Plan two days."), Done)
        strong.says(Words("Day 1 is the beach. "), Words("Day 2 is the museum."), Done)
        ask("More about day 2.")
        val told = "${TwoBrains.BEFORE}\nDay 1 is the beach. Day 2 is the museum.\n\n${TwoBrains.NOW}\nMore about day 2."
        assertEquals(told, quick.asked.last())
        quick.says(Words("It opens at nine."), Done)
        ask("Thanks.")
        assertEquals("Thanks.", quick.asked.last())
    }

    @Test
    fun `a stranger does not hear of an old answer`() {
        ask()
        quick.says(Words("THINK: Plan two days."), Done)
        strong.says(Words("Day 1 is the beach."), Done)
        worker.forward(ClaudeBrain.FORGET_MS)
        ask("What did you say?")
        assertEquals("What did you say?", quick.asked.last())
    }

    @Test
    fun `close ends both`() {
        ask()
        brain.close()
        worker.settle()
        quick.says(Words("Noon."), Done)
        assertTrue(quick.closed && strong.closed && events.isEmpty())
    }
}
