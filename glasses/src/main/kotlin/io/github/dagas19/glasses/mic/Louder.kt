package io.github.dagas19.glasses.mic

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Brings every voice to about the same loudness. The microphones are so quiet that the engine loses a voice from the
 * other side of the table and keeps only the wearer's. After a loud voice it comes back fast enough for a quiet answer.
 */
class Louder {
    private var gain = MOST

    fun make(piece: FloatArray): ShortArray {
        val peak = piece.maxOf { abs(it) }
        gain = minOf(gain * UP, MOST, if (peak > 0) PEAK / peak else MOST)
        return ShortArray(piece.size) { (piece[it] * gain).roundToInt().toShort() }
    }

    private companion object {
        /** A quarter of the full scale. */
        const val PEAK = 8192f
        const val MOST = 200f

        /** 0.4 decibels in a piece, 10 in a second. */
        val UP = 10f.pow(0.4f / 20)
    }
}
