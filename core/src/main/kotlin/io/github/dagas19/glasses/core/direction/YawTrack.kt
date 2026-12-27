package io.github.dagas19.glasses.core.direction

private const val KEPT = 128

/** The last head angles, to look up where the head was when a window of sound was heard. */
internal class YawTrack {
    private val yaws = FloatArray(KEPT)
    private val times = LongArray(KEPT)
    private var count = 0

    fun add(yaw: Float, atMs: Long) {
        yaws[count % KEPT] = yaw
        times[count % KEPT] = atMs
        count++
    }

    fun newest(): Float = if (count == 0) 0f else yaws[(count - 1) % KEPT]

    fun at(ms: Long): Float {
        var later = -1
        for (n in count - 1 downTo maxOf(0, count - KEPT)) {
            val i = n % KEPT
            if (times[i] <= ms) {
                if (later < 0) return yaws[i]
                val part = (ms - times[i]).toFloat() / (times[later] - times[i])
                return wrap(yaws[i] + part * wrap(yaws[later] - yaws[i]))
            }
            later = i
        }
        return if (later < 0) 0f else yaws[later]
    }
}
