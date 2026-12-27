package io.github.dagas19.glasses.mic

import kotlin.math.log10

/**
 * Tells a voice from the noise of the room by its loudness alone. When not sure it says yes:
 * sound sent for nothing costs a little battery, a lost word is lost.
 */
class VoiceGate {
    private var floor: Double? = null

    fun hasVoice(piece: FloatArray): Boolean {
        val square = piece.sumOf { it.toDouble() * it } / piece.size
        if (square == 0.0) return false
        val level = (10 * log10(square)).coerceAtLeast(LOWEST_DB)
        // Speech has gaps, so the quietest moments show the room. The slow rise follows a room that gets louder.
        val room = minOf(level, (floor ?: level) + RISE_DB)
        floor = room
        return level > room + ABOVE_DB
    }

    private companion object {
        const val ABOVE_DB = 6.0

        /** Below the noise of the microphones themselves. */
        const val LOWEST_DB = -12.0

        /** Half a decibel in a second. */
        const val RISE_DB = 0.02
    }
}
