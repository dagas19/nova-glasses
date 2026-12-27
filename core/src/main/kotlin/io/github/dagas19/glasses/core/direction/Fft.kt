package io.github.dagas19.glasses.core.direction

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Turns [size] samples (a power of two) into their frequencies, in place. */
internal class Fft(private val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { -sin(2 * PI * it / size).toFloat() }
    private val swapWith = IntArray(size) { Integer.reverse(it) ushr (Integer.numberOfLeadingZeros(size) + 1) }

    fun run(re: FloatArray, im: FloatArray) {
        for (i in 0 until size) {
            val j = swapWith[i]
            if (j > i) {
                val r = re[i]
                re[i] = re[j]
                re[j] = r
                val m = im[i]
                im[i] = im[j]
                im[j] = m
            }
        }
        var half = 1
        while (half < size) {
            val stride = size / (2 * half)
            var start = 0
            while (start < size) {
                for (k in 0 until half) {
                    val c = cosines[k * stride]
                    val s = sines[k * stride]
                    val a = start + k
                    val b = a + half
                    val r = re[b] * c - im[b] * s
                    val m = re[b] * s + im[b] * c
                    re[b] = re[a] - r
                    im[b] = im[a] - m
                    re[a] += r
                    im[a] += m
                }
                start += 2 * half
            }
            half *= 2
        }
    }
}
