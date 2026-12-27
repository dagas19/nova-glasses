package io.github.dagas19.glasses.net.line

import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.ToHub

/**
 * What waits in front of the socket, in the order it goes out. Only one thread may use it.
 * [lost] hears once about each gap in the sound, right before the sound goes on.
 */
internal class Waiting(private val lost: (fromMs: Long, toMs: Long) -> Unit) {
    sealed interface Item
    class Text(val message: ToHub) : Item
    class Sound(val frame: Frame) : Item

    private val items = ArrayDeque<Item>()
    private val logs = ArrayDeque<Log>()
    private var soundBytes = 0
    private var connected = false
    private var state: State? = null
    private var listen: Listen? = null
    private var gap: LongRange? = null

    fun add(m: ToHub) {
        when (m) {
            is Log -> {
                logs += m
                if (logs.size > MOST_LOGS) logs.removeFirst()
            }
            is State -> {
                state = m
                items.removeAll { it is Text && it.message is State }
                if (connected) items += Text(m)
            }
            is Listen -> {
                listen = m
                if (connected) items += Text(m)
            }
            is Got -> items += Text(m)
            else -> if (connected) items += Text(m)
        }
    }

    fun add(sound: Frame) {
        if (!connected) return lose(sound)
        items += Sound(sound)
        soundBytes += sound.data.size
        while (soundBytes > MOST_SOUND_BYTES) {
            val oldest = items.removeAt(items.indexOfFirst { it is Sound }) as Sound
            soundBytes -= oldest.frame.data.size
            lose(oldest.frame)
        }
    }

    fun next(): Item? {
        val item = items.removeFirstOrNull() ?: logs.removeFirstOrNull()?.let(::Text)
        if (item is Sound) soundBytes -= item.frame.data.size
        if (item is Sound || item is Text && item.message is Listen) tellGap()
        return item
    }

    fun isEmpty() = items.isEmpty() && logs.isEmpty()

    /** The hub may be a new one that knows nothing, or it missed the last change: it hears again what is true now. */
    fun connected() {
        connected = true
        listOfNotNull(listen, state).forEach { items.addFirst(Text(it)) }
    }

    fun disconnected() {
        connected = false
        items.forEach { if (it is Sound) lose(it.frame) }
        items.removeAll { it !is Text || it.message !is Got }
        soundBytes = 0
    }

    private fun lose(sound: Frame) {
        gap = (gap?.first ?: sound.atMs)..sound.atMs + sound.data.size / BYTES_PER_MS
    }

    private fun tellGap() {
        gap?.let { lost(it.first, it.last) }
        gap = null
    }

    companion object {
        const val BYTES_PER_MS = 32
        const val MOST_SOUND_BYTES = 2_000 * BYTES_PER_MS
        const val MOST_LOGS = 200
    }
}
