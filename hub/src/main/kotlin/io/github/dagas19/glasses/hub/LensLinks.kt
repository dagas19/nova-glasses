package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub

/** One connected lens: real glasses, or the browser lens on this computer ([local] = true). */
interface LensLink {
    /** Stays the same when the same lens connects again. */
    val id: String
    val local: Boolean

    /** Never waits and never calls the hub back. After a [io.github.dagas19.glasses.core.wire.Bye] the link should close. */
    fun send(m: ToGlasses)

    /** A piece of a spoken answer, 16 kHz, one channel. [number] = the id of its `Nova`. Empty = that was all. Never waits. */
    fun sound(number: Int, pcm: ShortArray) = Unit
}

/** What a lens connection tells the hub. For one link the calls come one after the other. */
interface LensLinks {
    /** The link is checked and allowed. Its first message is a Sync. */
    fun came(link: LensLink)

    fun message(link: LensLink, m: ToHub)

    /** [atMs] = when the first sample was heard, on the glasses' clock. */
    fun sound(link: LensLink, pcm: ShortArray, atMs: Long)

    fun gone(link: LensLink)
}
