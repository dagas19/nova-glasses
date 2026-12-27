package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.lens.Lens
import io.github.dagas19.glasses.core.lens.LensEffect
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.lens.Scene

/** Remembers all events and shows what a test sets. */
class FakeLens : Lens {
    val events = mutableListOf<LensEvent>()

    /** The answer to the next event only. */
    var nextEffects = emptyList<LensEffect>()
    var shown = Scene()

    override fun on(e: LensEvent): List<LensEffect> {
        events += e
        return nextEffects.also { nextEffects = emptyList() }
    }

    override fun scene() = shown
}
