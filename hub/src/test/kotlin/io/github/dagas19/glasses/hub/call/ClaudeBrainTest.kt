package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.hub.call.BrainEvent.Busy
import io.github.dagas19.glasses.hub.call.BrainEvent.Done
import io.github.dagas19.glasses.hub.call.BrainEvent.Failed
import io.github.dagas19.glasses.hub.call.BrainEvent.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class ClaudeBrainTest {
    private val worker = TestWorker()
    private val programs = FakePrograms(worker)
    private val events = mutableListOf<BrainEvent>()
    private val brain = ClaudeBrain(worker, { ZonedDateTime.parse("2026-12-27T01:45+09:00[Asia/Tokyo]") }, programs)

    private val program get() = programs.started.last()

    private fun ask(request: String = "What time is it?", out: MutableList<BrainEvent> = events) {
        brain.ask(request) { out += it }
        worker.settle()
    }

    private fun request(text: String) = ClaudeLine.request(
        "It is Sunday 27 December 2026, 01:45 here (Asia/Tokyo), Saturday 16:45 UTC.\n$text",
    )

    @Test
    fun `the program starts when a request may come and stays for the next one`() {
        worker.settle()
        assertEquals(0, programs.started.size)
        repeat(2) { brain.getReady() }
        worker.settle()
        assertEquals(1, programs.started.size)

        ask("What time is it in \"Tokyo\"?")
        program.words("It is 7:45 ")
        program.words("in the evening.")
        program.end()
        assertEquals(listOf(Words("It is 7:45 "), Words("in the evening."), Done), events)

        ask("And in Oslo?")
        assertEquals(listOf(request("What time is it in \"Tokyo\"?"), request("And in Oslo?")), program.written)
        assertTrue(program.written.none { '\n' in it })
        assertEquals(1, programs.started.size)
    }

    @Test
    fun `lines that are not part of the answer change nothing`() {
        ask()
        program.send("not json")
        program.send("""{"type":"system","subtype":"init","tools":[]}""")
        program.thinks()
        program.send("""{"type":"stream_event","event":{"type":"content_block_start","content_block":{"type":"text","text":""}}}""")
        program.send("""{"type":"assistant","message":{"content":[{"type":"text","text":"Noon."}]}}""")
        assertEquals(emptyList<BrainEvent>(), events)
    }

    @Test
    fun `after a stop nothing comes, and the next request waits for the end of the old answer`() {
        ask("Tell me a story.")
        program.words("Once")
        brain.stop()
        ask("What time is it?")
        program.words(" upon")
        assertEquals(listOf(request("Tell me a story."), ClaudeLine.STOP), program.written)

        program.stopped()
        assertEquals(request("What time is it?"), program.written.last())
        program.words("Noon.")
        program.end()
        assertEquals(listOf(Words("Once"), Words("Noon."), Done), events)
    }

    @Test
    fun `a new request stops the one before, also one that was not sent yet`() {
        val first = mutableListOf<BrainEvent>()
        val second = mutableListOf<BrainEvent>()
        ask("One", first)
        ask("Two", second)
        ask("Three")
        program.stopped()
        program.words("3")
        program.end()
        worker.forward(ClaudeBrain.SILENCE_MS)

        assertEquals(listOf(request("One"), ClaudeLine.STOP, request("Three")), program.written)
        assertEquals(emptyList<BrainEvent>(), first + second)
        assertEquals(listOf(Words("3"), Done), events)
    }

    @Test
    fun `without a line for 10 seconds the request ends, and the next one gets a new program`() {
        ask()
        worker.forward(9_999)
        assertEquals(emptyList<BrainEvent>(), events)
        worker.forward(1)
        assertEquals(listOf(Failed(ClaudeBrain.SLOW)), events)
        assertTrue(programs.started[0].closed)

        ask()
        assertEquals(2, programs.started.size)
        programs.started[0].words("Too late")
        program.words("Noon.")
        assertEquals(listOf(Failed(ClaudeBrain.SLOW), Words("Noon.")), events)
    }

    @Test
    fun `an answer that goes on may take longer than 10 seconds`() {
        ask()
        repeat(3) {
            worker.forward(9_000)
            program.words("word ")
        }
        program.end()
        assertEquals(Done, events.last())
        assertEquals(1, programs.started.size)
    }

    @Test
    fun `thinking is a sign of life, but after 2 minutes the request ends anyway`() {
        ask()
        repeat(13) {
            worker.forward(9_000)
            program.thinks()
        }
        worker.forward(2_999)
        assertEquals(emptyList<BrainEvent>(), events)
        worker.forward(1)
        assertEquals(listOf(Failed(ClaudeBrain.SLOW)), events)
        assertTrue(program.closed)
    }

    @Test
    fun `a line that is not for us and cannot be read is no sign of life`() {
        ask()
        worker.forward(9_000)
        program.send("not json")
        worker.forward(1_000)
        assertEquals(listOf(Failed(ClaudeBrain.SLOW)), events)
    }

    @Test
    fun `the first search is told, and a search may be silent for 30 seconds`() {
        ask()
        program.searches()
        program.searches()
        worker.forward(29_999)
        assertEquals(listOf(Busy(ClaudeBrain.SEARCHING)), events)

        program.goesOn()
        worker.forward(9_999)
        program.words("Noon.")
        program.end()
        assertEquals(listOf(Busy(ClaudeBrain.SEARCHING), Words("Noon."), Done), events)

        events.clear()
        ask()
        program.searches()
        worker.forward(30_000)
        assertEquals(listOf(Busy(ClaudeBrain.SEARCHING), Failed(ClaudeBrain.SLOW)), events)
    }

    @Test
    fun `after the results 10 seconds of silence are too long again`() {
        ask()
        program.searches()
        program.goesOn()
        worker.forward(10_000)
        assertEquals(Failed(ClaudeBrain.SLOW), events.last())
    }

    @Test
    fun `words before a search do not stick to the words after it`() {
        ask()
        program.words("Let me look.")
        program.searches()
        program.goesOn()
        program.words("Noon.")
        assertEquals("Let me look. Noon.", events.filterIsInstance<Words>().joinToString("") { it.text })
    }

    @Test
    fun `a search that does not stop holds the next request for 5 seconds only`() {
        ask("Who won?")
        program.searches()
        ask()
        worker.forward(4_000)
        program.thinks()
        assertEquals(1, programs.started.size)
        worker.forward(1_000)
        assertTrue(programs.started[0].closed)
        assertEquals(listOf(request("What time is it?")), program.written)
        program.words("Noon.")
        assertEquals(listOf(Busy(ClaudeBrain.SEARCHING), Words("Noon.")), events)
    }

    @Test
    fun `a program that does not stop is replaced and the waiting request goes to the new one`() {
        ask("Tell me a story.")
        worker.forward(5_000)
        brain.stop()
        ask()
        worker.forward(5_000)
        assertEquals(listOf(request("What time is it?")), program.written)
        assertEquals(2, programs.started.size)
        program.words("Noon.")
        program.end()
        assertEquals(listOf(Words("Noon."), Done), events)
    }

    @Test
    fun `after the program died the next request gets a new one`() {
        ask()
        program.die()
        assertEquals(listOf(Failed(ClaudeBrain.GONE)), events)
        assertEquals(1, programs.started.size)

        ask()
        assertEquals(2, programs.started.size)
        program.words("Noon.")
        program.end()
        assertEquals(listOf(Failed(ClaudeBrain.GONE), Words("Noon."), Done), events)
    }

    @Test
    fun `the wearer reads what is wrong, never the program's own text`() {
        listOf(
            "authentication_failed" to ClaudeBrain.NOT_SIGNED_IN,
            "rate_limit" to ClaudeBrain.AT_LIMIT,
            "server_error" to ClaudeBrain.NO_ANSWER,
        ).forEach { (why, text) ->
            events.clear()
            ask()
            program.fail(why)
            assertEquals(listOf(Failed(text)), events)
        }
    }

    @Test
    fun `2 minutes after the last request the talk is forgotten`() {
        ask()
        program.end()
        worker.forward(ClaudeBrain.FORGET_MS - 1)
        ask()
        program.end()
        worker.forward(ClaudeBrain.FORGET_MS - 1)
        assertEquals(1, programs.started.size)
        worker.forward(1)
        assertTrue(programs.started[0].closed)
        assertEquals(1, programs.started.size)

        ask()
        programs.started[0].die()
        assertEquals(listOf(request("What time is it?")), program.written)
        assertEquals(2, programs.started.size)
    }

    @Test
    fun `a program that got no request ends after 2 minutes too`() {
        brain.getReady()
        worker.forward(ClaudeBrain.FORGET_MS)
        assertTrue(program.closed)
        assertEquals(1, programs.started.size)
    }

    @Test
    fun `all programs run in one empty folder, and in a new one when the system threw it away`() {
        val folder = EmptyFolder.get()
        assertEquals(folder, EmptyFolder.get())
        assertEquals(0, folder.list()?.size)
        assertTrue(folder.delete())
        assertTrue(EmptyFolder.get().isDirectory)
    }

    @Test
    fun `without Claude Code on the computer the wearer is told, and it is looked for again`() {
        programs.installed = false
        ask()
        assertEquals(listOf(Failed(ClaudeBrain.MISSING)), events)
        programs.installed = true
        ask()
        assertEquals(1, programs.started.size)
    }

    @Test
    fun `close ends the program for good`() {
        ask()
        brain.close()
        worker.settle()
        assertTrue(program.closed)
        program.die()
        brain.getReady()
        ask()
        assertEquals(1, programs.started.size)
        assertEquals(emptyList<BrainEvent>(), events)
    }

    @Test
    fun `the program can search the web, and gets no other tool and no way around a question`() {
        Mind.entries.forEach { mind ->
            val command = claudeCommand(mind)
            fun valuesOf(name: String) = command.drop(command.indexOf(name) + 1).takeWhile { !it.startsWith("--") }
            assertEquals(listOf("WebSearch"), valuesOf("--tools"))
            assertEquals(listOf("WebSearch"), valuesOf("--allowedTools"))
            assertEquals(listOf("mcp__*"), valuesOf("--disallowedTools"))
            assertTrue(command.containsAll(listOf("--strict-mcp-config", "--safe-mode", "--restricted", "--no-session-persistence")))
            assertFalse(command.any { "dangerously" in it || "permission" in it })
        }
    }

    @Test
    fun `only the quick Claude is told how to ask the strong one`() {
        fun rulesOf(mind: Mind) = claudeCommand(mind).let { it[it.indexOf("--system-prompt") + 1] }
        assertTrue(TwoBrains.MARK in rulesOf(Mind.QUICK))
        assertFalse("THINK" in rulesOf(Mind.STRONG))
        assertTrue(claudeCommand(Mind.QUICK).containsAll(listOf("sonnet", "low")))
        assertTrue(claudeCommand(Mind.STRONG).containsAll(listOf("opus", "high")))
    }
}
