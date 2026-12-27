package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.HubLine
import io.github.dagas19.glasses.core.wire.ToHub

/** Remembers what was sent. A test plays the hub with [receive]. */
class FakeLine(private val out: (HubEvent) -> Unit) : HubLine {
    val sent = mutableListOf<ToHub>()
    val soundTimes = mutableListOf<Long>()
    var retries = 0
        private set
    var closed = false
        private set

    fun receive(event: HubEvent) {
        check(!closed) { "an event after close" }
        out(event)
    }

    override fun send(m: ToHub) {
        check(!closed) { "send after close" }
        sent += m
    }

    override fun sound(pcm: ShortArray, atMs: Long) {
        check(!closed) { "sound after close" }
        soundTimes += atMs
    }

    override fun retryNow() {
        check(!closed) { "retry after close" }
        retries++
    }

    override fun close() {
        closed = true
    }
}
