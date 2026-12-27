package io.github.dagas19.glasses.probe

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** Sound numbers per channel. Takes interleaved 16-bit samples and keeps none of them. */
class Levels(val channels: Int, private val sampleRate: Int) {
    private val peak = IntArray(channels)
    private val squares = DoubleArray(channels)
    private val zeros = LongArray(channels)
    private var samples = 0L
    private var firstNonZeroFrame = -1L

    val frames get() = samples / channels
    val hasSound get() = firstNonZeroFrame >= 0

    fun add(buffer: ShortArray, count: Int) {
        for (i in 0 until count) {
            // Counted over the whole recording: a read may stop in the middle of a frame.
            val channel = (samples % channels).toInt()
            val value = buffer[i].toInt()
            if (value == 0) {
                zeros[channel]++
            } else if (firstNonZeroFrame < 0) {
                firstNonZeroFrame = samples / channels
            }
            peak[channel] = maxOf(peak[channel], abs(value))
            squares[channel] += value.toDouble() * value
            samples++
        }
    }

    /** 0.0 to 1.0 of full scale. */
    fun peak(channel: Int) = peak[channel] / FULL_SCALE

    fun rms(channel: Int): Double {
        val count = count(channel)
        return if (count == 0L) 0.0 else sqrt(squares[channel] / count) / FULL_SCALE
    }

    /** Share of samples that are exactly zero. No samples at all counts as all zero. */
    fun zeroShare(channel: Int): Double {
        val count = count(channel)
        return if (count == 0L) 1.0 else zeros[channel].toDouble() / count
    }

    /** More than a stray sample: one channel is mostly alive and louder than the noise of the chip. */
    val hasRealSound
        get() = (0 until channels).any { zeroShare(it) < MAX_ZERO_SHARE && peak(it) > MIN_PEAK }

    /** Place in the sound itself, or null if everything was zero. */
    fun firstNonZeroMs(): Long? = if (hasSound) firstNonZeroFrame * 1000 / sampleRate else null

    private fun count(channel: Int) = samples / channels + if (samples % channels > channel) 1 else 0

    companion object {
        private const val FULL_SCALE = 32768.0
        const val MAX_ZERO_SHARE = 0.5

        /** About 65 steps of 32768. Low on purpose: the raw mics are said to be very quiet. */
        const val MIN_PEAK = 0.002

        /** Decibels below full scale, or null for silence. */
        fun decibel(level: Double): Double? = if (level <= 0.0) null else 20 * log10(level)
    }
}
