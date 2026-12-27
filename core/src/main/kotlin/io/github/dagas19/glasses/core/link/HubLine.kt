package io.github.dagas19.glasses.core.link

import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub

/** The glasses' side of the connection to the hub. It connects again by itself. News comes back as [HubEvent]s. */
interface HubLine {
    /** Never waits. Without a connection only what is still true later is kept. */
    fun send(m: ToHub)

    /** [atMs] = when the first sample was heard. */
    fun sound(pcm: ShortArray, atMs: Long)

    /** A new network, a tap or the display says that a try is worth it now. */
    fun retryNow()

    fun close()
}

enum class Link { NO_WIFI, NOT_PAIRED, SEARCHING, CONNECTED }

sealed interface HubEvent {
    data class Message(val message: ToGlasses) : HubEvent

    data class LinkChanged(val link: Link) : HubEvent

    /** A piece of a spoken answer, 16 kHz, one channel. [number] = the id of its `Nova`. Empty = that was all. */
    class Sound(val number: Int, val pcm: ShortArray) : HubEvent

    /** The connection was too slow: the sound between these times never left the glasses. */
    data class SoundLost(val fromMs: Long, val toMs: Long) : HubEvent
}
