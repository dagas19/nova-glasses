package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.talk.TalkSession
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Settings
import io.github.dagas19.glasses.core.wire.ToGlasses

/** Remembers what came in. A test sends captions with [say]. */
class FakeTalkSession(private val out: (ToGlasses) -> Unit) : TalkSession {
    val listens = mutableListOf<Listen>()
    val soundTimes = mutableListOf<Long>()
    val places = mutableListOf<Place>()
    val quiets = mutableListOf<Quiet>()
    val settings = mutableListOf<Settings>()
    var closed = false
        private set

    fun say(m: ToGlasses) {
        check(!closed) { "say after close" }
        out(m)
    }

    override fun listen(l: Listen) {
        check(!closed) { "listen after close" }
        listens += l
    }

    override fun sound(pcm: ShortArray, atMs: Long) {
        check(!closed) { "sound after close" }
        soundTimes += atMs
    }

    override fun place(p: Place) {
        check(!closed) { "place after close" }
        places += p
    }

    override fun quiet(q: Quiet) {
        check(!closed) { "quiet after close" }
        quiets += q
    }

    override fun set(s: Settings) {
        check(!closed) { "set after close" }
        settings += s
    }

    override fun close() {
        closed = true
    }
}
