package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker
import java.io.IOException

/** All work runs on the thread of the test, and time only goes on when the test says so. */
class TestWorker : Worker {
    private class Later(val atMs: Long, val work: () -> Unit)

    private val arrived = ArrayDeque<() -> Unit>()
    private val later = mutableListOf<Later>()
    var now = 0L
        private set

    override fun run(work: () -> Unit) {
        arrived += work
    }

    override fun after(ms: Long, work: () -> Unit): Waiting {
        val waiting = Later(now + ms, work)
        later += waiting
        return Waiting { later -= waiting }
    }

    /** Does what is due by now. */
    fun settle() = forward(0)

    fun forward(ms: Long) {
        val end = now + ms
        while (true) {
            val work = arrived.removeFirstOrNull()
            if (work != null) {
                work()
                continue
            }
            val next = later.filter { it.atMs <= end }.minByOrNull { it.atMs } ?: break
            later -= next
            now = next.atMs
            next.work()
        }
        now = end
    }
}

/** Remembers what it was asked. The test gives the answers. */
class FakeBrain : Brain {
    val asked = mutableListOf<String>()
    var ready = 0
    var stops = 0
    var closed = false
    lateinit var out: (BrainEvent) -> Unit

    override fun getReady() {
        ready++
    }

    override fun ask(request: String, out: (BrainEvent) -> Unit) {
        asked += request
        this.out = out
    }

    override fun stop() {
        stops++
    }

    override fun close() {
        closed = true
    }
}

/** Is still speaking until the test says how much sound came out. */
class FakeVoice : Voice {
    class Sentence(val text: String, private val done: (ShortArray) -> Unit) {
        var cancelled = false

        fun sounds(samples: Int) = done(ShortArray(samples) { 1 })
    }

    val said = mutableListOf<Sentence>()

    override fun say(text: String, done: (ShortArray) -> Unit): Waiting {
        val sentence = Sentence(text, done).also { said += it }
        return Waiting { sentence.cancelled = true }
    }
}

/** Stands in for Claude Code on this computer. */
internal class FakePrograms(private val worker: TestWorker) : Start {
    inner class FakeProgram(private val line: (String) -> Unit, private val ended: () -> Unit) : Program {
        val written = mutableListOf<String>()
        var closed = false

        override fun write(line: String) {
            written += line
        }

        override fun close() {
            closed = true
        }

        fun words(text: String) =
            send("""{"type":"stream_event","event":{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"$text"}}}""")

        fun thinks() =
            send("""{"type":"stream_event","event":{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"Hm"}}}""")

        fun searches() =
            send("""{"type":"stream_event","event":{"type":"content_block_start","content_block":{"type":"tool_use","name":"WebSearch"}}}""")

        fun goesOn() = send("""{"type":"stream_event","event":{"type":"message_start","message":{"role":"assistant"}}}""")

        fun end() = send("""{"type":"result","subtype":"success","is_error":false,"result":"all of it"}""")

        fun stopped() = send("""{"type":"result","subtype":"error_during_execution","is_error":true}""")

        fun fail(why: String) {
            send("""{"type":"assistant","message":{"content":[{"type":"text","text":"Please run /login"}]},"error":"$why"}""")
            send("""{"type":"result","subtype":"success","is_error":true,"result":"Please run /login"}""")
        }

        fun send(text: String) {
            line(text)
            worker.settle()
        }

        fun die() {
            ended()
            worker.settle()
        }
    }

    val started = mutableListOf<FakeProgram>()
    var installed = true

    override fun invoke(line: (String) -> Unit, ended: () -> Unit): Program {
        if (!installed) throw IOException("no such program")
        return FakeProgram(line, ended).also { started += it }
    }
}
