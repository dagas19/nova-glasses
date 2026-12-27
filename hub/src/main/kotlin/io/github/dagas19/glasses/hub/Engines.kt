package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.EngineStream
import io.github.dagas19.glasses.core.speech.SpeechEngine
import io.github.dagas19.glasses.hub.browser.SAMPLE
import io.github.dagas19.glasses.net.engine.EngineTrouble

/** Plays the sample talk when that was asked for, else [live] listens. [live] is null when there is no key for it. */
class Engines(private val sample: SpeechEngine, private val live: SpeechEngine?) : SpeechEngine {
    override fun open(setup: EngineSetup, out: (EngineEvent) -> Unit): EngineStream =
        (if (setup.mic == SAMPLE) sample else live ?: NoKey).open(setup, out)
}

private object NoKey : SpeechEngine {
    override fun open(setup: EngineSetup, out: (EngineEvent) -> Unit): EngineStream {
        out(EngineEvent.Failed(EngineTrouble.KEY, retry = false))
        return Silent
    }
}

private object Silent : EngineStream {
    override fun sound(pcm: ShortArray, atMs: Long) = Unit
    override fun finishNow() = Unit
    override fun keepAlive() = Unit
    override fun close() = Unit
}
