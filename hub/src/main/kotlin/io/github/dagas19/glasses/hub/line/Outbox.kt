package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Clear
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Patch
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.ToGlasses
import kotlinx.serialization.json.JsonObject

/** What waits for one link. Of a line or a patch only the newest waits, at the end: it may need what came before it. */
internal class Outbox {
    private val waiting = ArrayDeque<ToGlasses>()
    private var ended = false

    fun add(m: ToGlasses): Unit = synchronized(this) {
        if (ended) return
        when (m) {
            is Line -> {
                waiting.removeAll { it is Line && it.id == m.id }
                waiting += m
            }
            is Patch -> {
                val before = waiting.filterIsInstance<Patch>().find { it.id == m.id }
                dropPatches(m.id)
                waiting += if (before == null) m else Patch(m.id, JsonObject(before.set + m.set))
            }
            is Put -> {
                dropPatches(m.card.id)
                waiting += m
            }
            is Clear -> {
                dropPatches(m.id)
                waiting += m
            }
            is Bye -> {
                ended = true
                waiting.clear()
                waiting += m
            }
            else -> waiting += m
        }
    }

    fun next(): ToGlasses? = synchronized(this) { waiting.removeFirstOrNull() }

    private fun dropPatches(cardId: String) = waiting.removeAll { it is Patch && it.id == cardId }
}
