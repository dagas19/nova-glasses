package io.github.dagas19.glasses.core.direction

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

internal const val RATE = 16_000
internal const val WINDOW = 1024
internal const val HOP = 320

private const val FIRST_BIN = 300 * WINDOW / RATE + 1
private const val LAST_BIN = 4500 * WINDOW / RATE
private const val BINS = LAST_BIN - FIRST_BIN + 1
private const val LEARN_WINDOWS = 15
private const val FLOOR_FALL = 0.1f
private const val FLOOR_RISE = 1.004f

/** Scores each side of the head for one window of sound: how well the delays between all pairs of microphones fit it (GCC-PHAT). */
internal class SideScores(mics: List<MicPlace>, front: Boolean) {
    /** 1 = every frequency comes from this side. */
    val map = FloatArray(SIDES)

    /** Loudness over the steady noise of the room, in dB. */
    var level = 0f
        private set

    private val sides = if (front) (0 until SIDES).filter { sideOf(it) in -90f..90f } else (0 until SIDES).toList()
    private val sums = FloatArray(sides.size)
    private val pairs = mics.indices.flatMap { i -> (i + 1 until mics.size).map { j -> i to j } }
    private val firstOf = IntArray(pairs.size) { pairs[it].first }
    private val secondOf = IntArray(pairs.size) { pairs[it].second }
    private val cosines = table(mics, ::cos)
    private val sines = table(mics, ::sin)

    private val hann = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / (WINDOW - 1))).toFloat() }
    private val fft = Fft(WINDOW)
    private val re = FloatArray(WINDOW)
    private val im = FloatArray(WINDOW)
    private val specRe = Array(mics.size) { FloatArray(BINS) }
    private val specIm = Array(mics.size) { FloatArray(BINS) }
    private val power = FloatArray(BINS)
    private val floor = FloatArray(BINS)
    private var learned = 0

    private fun table(mics: List<MicPlace>, wave: (Double) -> Double) = Array(pairs.size) { p ->
        val (i, j) = pairs[p]
        FloatArray(BINS * sides.size) {
            val side = sideOf(sides[it % sides.size])
            val frequency = (FIRST_BIN + it / sides.size) * RATE.toDouble() / WINDOW
            wave(2 * PI * frequency * (mics[i].delay(side) - mics[j].delay(side))).toFloat()
        }
    }

    /** [rings] = the last [WINDOW] samples of each microphone, the oldest at [start]. */
    fun hear(rings: Array<FloatArray>, start: Int) {
        for (mic in rings.indices step 2) spectra(rings, start, mic)
        sums.fill(0f)
        level = 0f
        if (measurePower(rings.size)) {
            follow()
            for (bin in 0 until BINS) {
                val weight = 1 - 2 * floor[bin] / power[bin]
                if (weight > 0) for (pair in firstOf.indices) add(pair, bin, weight)
            }
            level = 10 * log10(power.sum() / floor.sum())
        }
        for (i in sums.indices) map[sides[0] + i] = sums[i] / (firstOf.size * BINS)
    }

    /** Two real signals go through one transform, as its real and its imaginary part. */
    private fun spectra(rings: Array<FloatArray>, start: Int, mic: Int) {
        val two = mic + 1 < rings.size
        for (i in 0 until WINDOW) {
            val at = (start + i) % WINDOW
            re[i] = rings[mic][at] * hann[i]
            im[i] = if (two) rings[mic + 1][at] * hann[i] else 0f
        }
        fft.run(re, im)
        for (bin in 0 until BINS) {
            val k = FIRST_BIN + bin
            val m = WINDOW - k
            specRe[mic][bin] = (re[k] + re[m]) / 2
            specIm[mic][bin] = (im[k] - im[m]) / 2
            if (two) {
                specRe[mic + 1][bin] = (im[k] + im[m]) / 2
                specIm[mic + 1][bin] = (re[m] - re[k]) / 2
            }
        }
    }

    /** False for pure zeros: a microphone that is not running yet says nothing about the noise of the room. */
    private fun measurePower(mics: Int): Boolean {
        var any = false
        for (bin in 0 until BINS) {
            var sum = 0f
            for (mic in 0 until mics) sum += specRe[mic][bin] * specRe[mic][bin] + specIm[mic][bin] * specIm[mic][bin]
            power[bin] = sum / mics
            if (sum > 0) any = true
        }
        return any
    }

    /** The noise floor: the mean of the first windows, then down fast and up slowly. */
    private fun follow() {
        val learning = learned < LEARN_WINDOWS
        if (learning) learned++
        for (bin in 0 until BINS) {
            val now = floor[bin]
            floor[bin] = when {
                learning -> now + (power[bin] - now) / learned
                power[bin] < now -> now + (power[bin] - now) * FLOOR_FALL
                else -> now * FLOOR_RISE
            }
        }
    }

    private fun add(pair: Int, bin: Int, weight: Float) {
        val i = firstOf[pair]
        val j = secondOf[pair]
        val real = specRe[i][bin] * specRe[j][bin] + specIm[i][bin] * specIm[j][bin]
        val imaginary = specIm[i][bin] * specRe[j][bin] - specRe[i][bin] * specIm[j][bin]
        val size = sqrt(real * real + imaginary * imaginary)
        if (size == 0f) return
        val a = real / size * weight
        val b = imaginary / size * weight
        val c = cosines[pair]
        val s = sines[pair]
        val row = bin * sums.size
        val out = sums
        for (side in out.indices) out[side] += a * c[row + side] - b * s[row + side]
    }
}
