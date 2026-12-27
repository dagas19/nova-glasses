package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.lines.LineBuilder
import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.ToGlasses

/** Remembers words and places and gives out, once, the messages a test sets. */
class FakeLineBuilder : LineBuilder {
    val words = mutableListOf<EngineEvent.Words>()
    val places = mutableListOf<Place>()
    var next = emptyList<ToGlasses>()
    var talks = 0

    override fun newTalk() {
        talks++
    }

    override fun words(e: EngineEvent.Words) {
        words += e
    }

    override fun place(p: Place) {
        places += p
    }

    override fun take(): List<ToGlasses> = next.also { next = emptyList() }
}
