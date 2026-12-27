package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Clear
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.Patch
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.ToGlasses
import kotlinx.serialization.json.JsonObject

/**
 * What waits for one link. Of a line or a patch only the newest waits, at the end: it may need what came before it.
 * Sound waits only for the newest answer, and behind all texts.
 */
internal class Outbox {
    private val waiting = ArrayDeque<ToGlasses>()
    private val sounds = ArrayDeque<Frame>()
    private var answer = 0
    private var ended = false

    fun add(sound: Frame): Unit = synchronized(this) {
        if (ended || sound.number < answer) return
        startAnswer(sound.number)
        sounds += sound
    }

    fun nextSound(): Frame? = synchronized(this) { sounds.removeFirstOrNull() }

    /** False when a newer answer started since [sound] was taken. */
    fun wants(sound: Frame): Boolean = synchronized(this) { sound.number == answer }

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
            is Nova -> {
                startAnswer(m.id)
                waiting.removeAll { it is Nova }
                waiting += m
            }
            is Bye -> {
                ended = true
                sounds.clear()
                waiting.clear()
                waiting += m
            }
            else -> waiting += m
        }
    }

    fun next(): ToGlasses? = synchronized(this) { waiting.removeFirstOrNull() }

    private fun startAnswer(number: Int) {
        if (number > answer) sounds.clear()
        answer = maxOf(answer, number)
    }

    private fun dropPatches(cardId: String) = waiting.removeAll { it is Patch && it.id == cardId }
}
