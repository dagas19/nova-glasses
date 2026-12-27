package io.github.dagas19.glasses.core.fake

import io.github.dagas19.glasses.core.direction.PlaceFinder
import io.github.dagas19.glasses.core.direction.PlaceTag

/** Gives out saved places as soon as the sound has passed them. */
class FakeFinder(tags: List<PlaceTag>) : PlaceFinder {
    private val waiting = ArrayDeque(tags.sortedBy { it.place.at })
    private var heardUntil = Long.MIN_VALUE
    var yaw: Float? = null
        private set

    override fun sound(raw: Array<ShortArray>, atMs: Long) {
        heardUntil = atMs
    }

    override fun head(yaw: Float, atMs: Long) {
        this.yaw = yaw
    }

    override fun take(): List<PlaceTag> = buildList {
        while (waiting.isNotEmpty() && waiting.first().place.let { it.at + it.ms } <= heardUntil) {
            add(waiting.removeFirst())
        }
    }
}
