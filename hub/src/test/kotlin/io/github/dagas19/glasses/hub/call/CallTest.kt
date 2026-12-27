package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Do
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.ToGlasses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CallTest {
    private val worker = TestWorker()
    private val brain = FakeBrain()
    private val voice = FakeVoice()
    private val sent = mutableListOf<ToGlasses>()
    private val sounds = mutableListOf<Pair<Int, Int>>()
    private val call = Call(brain, voice, worker, { worker.now }, 7, { sent += it }) { id, pcm -> sounds += id to pcm.size }

    private fun hear(text: String, final: Boolean = true, kind: WordKind = WordKind.AS_IS) {
        call.heard(EngineEvent.Words(listOf(Word(text, null, null, "1", final, kind, "en"))))
        worker.settle()
    }

    private fun answer(vararg events: BrainEvent) {
        events.forEach(brain.out)
        worker.settle()
    }

    private fun say(text: String) = answer(BrainEvent.Words(text))

    private fun speak(samples: Int) {
        voice.said.last().sounds(samples)
        worker.settle()
    }

    private fun played(id: Int, stopped: Boolean = false) {
        call.ended(id, stopped)
        worker.settle()
    }

    @Test
    fun `an answer that was cut short by a lost line still comes to its end`() {
        hear("Nova, what time is it in Oslo?")
        say("It is five. ")
        played(7)
        say("In the evening.")
        answer(BrainEvent.Done)
        worker.forward(1_000)
        assertEquals("It is five. In the evening.", sent.filterIsInstance<Nova>().last().say)
    }

    @Test
    fun `the wearer sees at once that he is heard, and the answer grows and is spoken`() {
        hear("Nova", final = false)
        assertEquals(listOf(Nova(7, "", "", false)), sent)
        assertEquals(1, brain.ready)
        worker.forward(200)
        hear("Nova, what time", final = false)
        worker.forward(200)
        hear("Nova, what time is it?")
        assertEquals(listOf("what time is it?"), brain.asked)

        worker.forward(500)
        say("It is noon. ")
        assertTrue(voice.said.isEmpty())
        worker.forward(200)
        say("Time to eat")
        assertEquals(listOf("It is noon."), voice.said.map { it.text })
        worker.forward(200)
        answer(BrainEvent.Words("."), BrainEvent.Done)
        speak(1_300)
        assertEquals(listOf("It is noon.", "Time to eat."), voice.said.map { it.text })
        speak(100)

        val ask = "what time is it?"
        assertEquals(
            listOf(
                Nova(7, "", "", false),
                Nova(7, "what time", "", false),
                Nova(7, ask, "", false),
                Nova(7, ask, "It is ", false),
                Nova(7, ask, "It is noon. Time ", false),
                Nova(7, ask, "It is noon. Time to eat.", false),
                Nova(7, ask, "It is noon. Time to eat.", true),
            ),
            sent,
        )
        assertEquals(listOf(7 to 1_280, 7 to 20, 7 to 100, 7 to 0), sounds)
    }

    @Test
    fun `words that were only translated are not for Nova`() {
        hear("Nova, what time is it?", kind = WordKind.TRANSLATION)
        assertTrue(sent.isEmpty())
        hear("Nova, ano oras na?", kind = WordKind.ORIGINAL)
        assertEquals(listOf("ano oras na?"), brain.asked)
    }

    @Test
    fun `a pause of a second ends a sentence, but only when its words cannot change any more`() {
        hear("Nova, what time is it")
        worker.forward(999)
        assertTrue(brain.asked.isEmpty())
        worker.forward(1)
        assertEquals(listOf("what time is it"), brain.asked)

        hear("Nova, what day is it", final = false)
        worker.forward(2_000)
        assertEquals(1, brain.asked.size)
        hear("Nova, what day is it")
        assertEquals("what day is it", brain.asked.last())
        worker.forward(60_000)
        assertEquals(2, brain.asked.size)
    }

    @Test
    fun `words that never become final do not block what comes next`() {
        hear("Nova, what", final = false)
        worker.forward(Call.PAUSE_MS + Call.LOST_MS)
        hear("It is late.")
        assertTrue(brain.asked.isEmpty())
        hear("Nova, what time is it?")
        assertEquals(listOf("what time is it?"), brain.asked)
    }

    @Test
    fun `after the name alone the call ends in 8 seconds`() {
        hear("Nova.")
        worker.forward(7_999)
        assertEquals(listOf(Nova(7, "", "", false)), sent)
        worker.forward(1)
        assertEquals(Nova(7, "", "", true), sent.last())
        assertTrue(sounds.isEmpty() && brain.asked.isEmpty())
    }

    @Test
    fun `the request may come after the name, and keeps the id`() {
        hear("Nova.")
        worker.forward(3_000)
        hear("What time is it?")
        assertEquals(Nova(7, "What time is it?", "", false), sent.last())
        assertEquals(1, brain.asked.size)
    }

    @Test
    fun `a longer word takes the call back at once`() {
        hear("Nova", final = false)
        hear("Novak won.")
        assertEquals(listOf(Nova(7, "", "", false), Nova(7, "", "", true)), sent)
    }

    @Test
    fun `the fixed commands never reach the brain`() {
        val commands = mapOf(
            "translate" to listOf("translate", "Start translating.", "Translate this, please.", "Please translate!"),
            "stop" to listOf("Stop.", "STOP TRANSLATING", "please stop translation."),
            "up" to listOf("Move up.", "move it up", "Higher, please."),
            "down" to listOf("Move down.", "move it down", "lower"),
            "bigger" to listOf("Bigger.", "bigger text", "Please make it bigger."),
            "smaller" to listOf("Smaller.", "smaller text", "make it smaller"),
            "brighter" to listOf("Brighter!", "make it brighter"),
            "darker" to listOf("Darker.", "make it darker", "dimmer"),
        )
        commands.forEach { (what, texts) ->
            texts.forEach { text ->
                sent.clear()
                hear("Nova, $text")
                worker.forward(Call.PAUSE_MS)
                assertEquals(text, Do(what), sent.last())
                assertTrue(text, (sent[sent.size - 2] as Nova).done)
            }
        }
        assertTrue(brain.asked.isEmpty() && sounds.isEmpty())
        hear("Nova, translate good morning.")
        assertEquals(listOf("translate good morning."), brain.asked)
    }

    @Test
    fun `without the name nobody changes the picture`() {
        hear("Nova, what time is it?")
        say("Noon.")
        answer(BrainEvent.Done)
        speak(100)
        played(7)
        hear("Lower.")
        worker.forward(Call.PAUSE_MS)
        assertTrue(sent.none { it is Do })
        assertEquals("Lower.", brain.asked.last())
    }

    private fun hearFrom(mark: String, text: String, final: Boolean = true) {
        call.heard(EngineEvent.Words(listOf(Word(text, null, null, mark, final, WordKind.AS_IS, "en"))))
        worker.settle()
    }

    @Test
    fun `a request may have more than one sentence`() {
        hear("Nova, think hard. ")
        assertEquals(listOf("think hard."), brain.asked)
        worker.forward(300)
        hear("Plan three", final = false)
        assertEquals("nobody answers half a request", 1, brain.stops)
        assertEquals(Nova(8, "think hard. Plan three", "", false), sent.last())
        worker.forward(500)
        hear("Plan three days in Tokyo.")
        assertEquals(listOf("think hard.", "think hard. Plan three days in Tokyo."), brain.asked)
        worker.forward(WakeWord.GOES_ON_MS + 1)
        hear(" It is late.")
        assertEquals(2, brain.asked.size)
    }

    @Test
    fun `another speaker and what is said during the answer are no part of the request`() {
        hear("Nova, what time is it?")
        hearFrom("2", " I am hungry.")
        assertEquals(listOf("what time is it?"), brain.asked)
        hear(" Nova, what day is it?")
        say("Monday.")
        hear(" I thought so.")
        assertEquals(listOf("what time is it?", "what day is it?"), brain.asked)
        assertEquals(1, brain.stops)
    }

    @Test
    fun `after a command the next sentence is not for Nova`() {
        hear("Nova, translate.")
        hear(" Where is the station?")
        assertTrue(brain.asked.isEmpty())
    }

    @Test
    fun `a next sentence that the engine takes back does not lose the request`() {
        hear("Nova, what time is it?")
        hear(" And", final = false)
        assertEquals(1, brain.stops)
        call.heard(EngineEvent.Words(emptyList()))
        worker.settle()
        assertEquals(listOf("what time is it?", "what time is it?"), brain.asked)
    }

    @Test
    fun `not more than 10 messages a second, and the last one is whole`() {
        hear("Nova, tell me a story.")
        worker.forward(1_000)
        sent.clear()
        repeat(100) {
            say("word$it ")
            worker.forward(10)
        }
        assertTrue("${sent.size}", sent.size in 9..11)
        answer(BrainEvent.Done)
        val last = sent.last() as Nova
        assertTrue(last.done && last.say.endsWith("word99 "))
        sent.clear()
        worker.forward(1_000)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a failure is the answer, shown and spoken`() {
        hear("Nova, what time is it?")
        answer(BrainEvent.Failed("Claude is not signed in."))
        assertEquals(Nova(7, "what time is it?", "Claude is not signed in.", true), sent.last())
        assertEquals("Claude is not signed in.", voice.said.single().text)
        speak(0)
        assertEquals(listOf(7 to 0), sounds)

        hear("Nova, and now?")
        worker.forward(100)
        say("It is")
        answer(BrainEvent.Failed("Too slow."))
        assertEquals(Nova(8, "and now?", "It is\nToo slow.", true), sent.last())
    }

    @Test
    fun `what Nova does is shown until the answer takes its place, and never spoken`() {
        hear("Nova, who won?")
        worker.forward(100)
        answer(BrainEvent.Busy("Searching the web."))
        assertEquals(Nova(7, "who won?", "Searching the web.", false), sent.last())
        worker.forward(20_000)
        assertTrue("the glasses still listen", voice.said.isEmpty() && sounds.isEmpty())

        say("Ann won. ")
        worker.forward(100)
        assertEquals(Nova(7, "who won?", "Ann ", false), sent.last())
        answer(BrainEvent.Busy("Searching again."), BrainEvent.Done)
        speak(200)
        assertEquals(Nova(7, "who won?", "Ann won. ", true), sent.last())
        assertEquals(listOf("Ann won."), voice.said.map { it.text })
        assertEquals(listOf(7 to 200, 7 to 0), sounds)
    }

    @Test
    fun `what Nova does is not in an answer that has no words`() {
        hear("Nova, who won?")
        answer(BrainEvent.Busy("Searching the web."), BrainEvent.Failed("Too slow."))
        assertEquals("Too slow.", (sent.last() as Nova).say)
        hear("Nova, who won?")
        answer(BrainEvent.Busy("Searching the web."), BrainEvent.Done)
        assertEquals(Nova(8, "who won?", "", true), sent.last())
    }

    @Test
    fun `a new request takes the place of the old one`() {
        hear("Nova, tell me a story.")
        val old = brain.out
        say("Once. Upon a time there was")
        hear("Nova, what time is it?")
        assertEquals(1, brain.stops)
        assertTrue(voice.said.single().cancelled)
        speak(100)
        old(BrainEvent.Words(" a time"))
        worker.forward(1_000)
        assertEquals(Nova(8, "what time is it?", "", false), sent.last())
        assertTrue(sounds.isEmpty())
    }

    @Test
    fun `for 8 seconds after the sound one sentence needs no name`() {
        hear("Nova, what time is it?")
        say("Noon.")
        answer(BrainEvent.Done)
        speak(100)
        played(7)
        assertEquals(0, brain.stops)
        worker.forward(2_000)
        hear("And in Oslo?")
        assertEquals("And in Oslo?", brain.asked.last())
        assertEquals(8, (sent.last() as Nova).id)

        answer(BrainEvent.Words("Eleven."), BrainEvent.Done)
        speak(100)
        played(8)
        hear("Let us go.")
        assertEquals("only an answer to the name opens the 8 seconds", 2, brain.asked.size)
    }

    @Test
    fun `also after a lost line the next sentence needs no name`() {
        hear("Nova, what time is it?")
        say("Noon.")
        answer(BrainEvent.Done)
        played(7)
        speak(100)
        hear("And in Oslo?")
        assertEquals("And in Oslo?", brain.asked.last())
    }

    @Test
    fun `an address in an answer is never shown and never spoken`() {
        hear("Nova, who am I?")
        listOf("You are ann", ".lee@exa", "mple.com. Or ann dot", " lee at ex", "ample dot com", ". Is that all?").forEach {
            say(it)
            worker.forward(100)
        }
        answer(BrainEvent.Done)
        repeat(3) { speak(0) }
        val text = "You are [hidden]. Or [hidden]. Is that all?"
        assertEquals(text, (sent.last() as Nova).say)
        assertEquals(text, voice.said.joinToString(" ") { it.text })
        assertTrue(sent.none { "ann" in (it as Nova).say || "ample" in it.say })
    }

    @Test
    fun `the wearer can stop an answer, and an older id stops nothing`() {
        hear("Nova, one.")
        hear("Nova, two.")
        say("It is. Some very old")
        played(7, stopped = true)
        assertEquals(1, brain.stops)
        played(8, stopped = true)
        assertEquals(2, brain.stops)
        assertTrue(voice.said.single().cancelled)
        sent.clear()
        say(" long story.")
        worker.forward(1_000)
        assertTrue(sent.isEmpty())
        hear("Thanks.")
        assertEquals(2, brain.asked.size)
    }

    @Test
    fun `a lens that comes back sees the answer again, and nothing is asked twice`() {
        hear("Nova, what time is it?")
        say("Noon.")
        answer(BrainEvent.Done)
        speak(100)
        sent.clear()
        sounds.clear()
        call.cameBack()
        worker.settle()
        assertEquals(listOf(Nova(7, "what time is it?", "Noon.", true)), sent)
        assertEquals(listOf(7 to 0), sounds)
        assertEquals(1, brain.asked.size)

        played(7)
        sent.clear()
        call.cameBack()
        worker.settle()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `close ends the brain and the voice`() {
        hear("Nova, tell me a story.")
        say("Once. Upon a time there was")
        call.close()
        worker.settle()
        assertTrue(brain.closed && voice.said.single().cancelled)
    }
}
