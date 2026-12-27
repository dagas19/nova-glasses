package io.github.dagas19.glasses.core.talk

import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Settings

/**
 * One wearer's captions: sound and places go in, messages for the glasses go to a callback given at creation.
 * It opens and closes the engine stream by itself. Calls may come from any thread and never wait.
 */
interface TalkSession : AutoCloseable {
    fun listen(l: Listen)

    /** [atMs] = when the first sample was heard, on the glasses' clock. */
    fun sound(pcm: ShortArray, atMs: Long)

    fun place(p: Place)

    fun quiet(q: Quiet)

    /** Only the fields that are not null change. */
    fun set(s: Settings)
}
