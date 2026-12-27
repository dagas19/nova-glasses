package io.github.dagas19.glasses.core.direction

import io.github.dagas19.glasses.core.wire.Place

/** Hears from which side a voice comes, and keeps a list of the places where people sit. */
interface PlaceFinder {
    /** [raw] = one array for each microphone, 16 kHz, all of the same length. [atMs] = when the first sample was heard. */
    fun sound(raw: Array<ShortArray>, atMs: Long)

    /** [yaw] = how far the head is turned, in degrees, more = to the right. Zero may be anywhere. */
    fun head(yaw: Float, atMs: Long)

    /** What is new since the last call. */
    fun take(): List<PlaceTag>
}

/**
 * [place] goes to the hub as it is. [turn] stays on the glasses, for the arrow: degrees from where the wearer looks
 * to the one who speaks now, more = to the right, 180 = behind. Null when nobody speaks or the side is not known.
 */
data class PlaceTag(val place: Place, val turn: Float?)
