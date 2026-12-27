package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.ToGlasses

/** Joins words and places into lines: who said what. */
interface LineBuilder {
    /** Forgets all words and people. The numbers of the lines count on, so an old line is never taken for a new one. */
    fun newTalk()

    fun words(e: EngineEvent.Words)

    fun place(p: Place)

    /** The Line and Who messages that are new since the last call. */
    fun take(): List<ToGlasses>
}
