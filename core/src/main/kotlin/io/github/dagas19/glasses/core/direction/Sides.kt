package io.github.dagas19.glasses.core.direction

import kotlin.math.floor

/** A map holds one score for each side, all round, in steps of [STEP] degrees from -180. */
internal const val STEP = 4
internal const val SIDES = 360 / STEP

internal fun sideOf(index: Int): Float = (index * STEP - 180).toFloat()

internal fun wrap(degrees: Float): Float {
    val turned = (degrees + 180) % 360
    return (if (turned < 0) turned + 360 else turned) - 180
}

/** Writes [map] into [out] so that side s of [out] is side s + [by] of [map]. */
internal fun turnMap(map: FloatArray, by: Float, out: FloatArray) {
    val shift = (wrap(by) + 360) / STEP
    val whole = floor(shift).toInt()
    val part = shift - whole
    for (i in 0 until SIDES) {
        out[i] = (1 - part) * map[(i + whole) % SIDES] + part * map[(i + whole + 1) % SIDES]
    }
}
