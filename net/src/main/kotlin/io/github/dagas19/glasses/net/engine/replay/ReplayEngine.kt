package io.github.dagas19.glasses.net.engine.replay

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.EngineStream
import io.github.dagas19.glasses.core.speech.SpeechEngine
import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker

/**
 * Plays a saved talk from its start in every stream. It needs no sound and does not listen to any.
 * With [realTime] false everything comes at once. [clock] = the glasses' clock.
 */
class ReplayEngine(
    private val talk: List<SavedEvent>,
    private val worker: Worker,
    private val clock: () -> Long,
    private val realTime: Boolean = true,
) : SpeechEngine {
    override fun open(setup: EngineSetup, out: (EngineEvent) -> Unit): EngineStream {
        val startMs = clock()
        val waiting = talk.map { saved ->
            worker.after(if (realTime) saved.atMs else 0) { out(saved.event.movedBy(startMs)) }
        }
        return Stream(waiting)
    }

    private class Stream(private val waiting: List<Waiting>) : EngineStream {
        override fun sound(pcm: ShortArray, atMs: Long) = Unit

        /** The saved talk holds its own answers to this. */
        override fun finishNow() = Unit

        override fun keepAlive() = Unit

        override fun close() = waiting.forEach { it.cancel() }
    }
}
