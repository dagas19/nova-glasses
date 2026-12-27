package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.EngineStream
import io.github.dagas19.glasses.core.speech.SpeechEngine

/** An answer that comes as soon as the sound has reached [atMs]. */
data class SavedAnswer(val atMs: Long, val event: EngineEvent)

/** Plays saved answers, in every stream from the start, and remembers what it was asked. [rest] = the words that a finish brings out. */
class FakeEngine(private val answers: List<SavedAnswer>, private val rest: EngineEvent.Words? = null) : SpeechEngine {
    val streams = mutableListOf<Stream>()

    override fun open(setup: EngineSetup, out: (EngineEvent) -> Unit): Stream =
        Stream(setup, answers, rest, out).also { streams += it }

    class Stream(
        val setup: EngineSetup,
        answers: List<SavedAnswer>,
        private val rest: EngineEvent.Words?,
        private val out: (EngineEvent) -> Unit,
    ) : EngineStream {
        private val waiting = ArrayDeque(answers.sortedBy { it.atMs })
        val soundTimes = mutableListOf<Long>()
        var finishes = 0
            private set
        var keepAlives = 0
            private set
        var closed = false
            private set

        override fun sound(pcm: ShortArray, atMs: Long) {
            check(!closed) { "sound after close" }
            soundTimes += atMs
            while (waiting.isNotEmpty() && waiting.first().atMs <= atMs) out(waiting.removeFirst().event)
        }

        override fun finishNow() {
            check(!closed) { "finishNow after close" }
            finishes++
            rest?.let(out)
            out(EngineEvent.Finished)
        }

        override fun keepAlive() {
            check(!closed) { "keepAlive after close" }
            keepAlives++
        }

        override fun close() {
            closed = true
        }
    }
}
