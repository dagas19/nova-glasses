package io.github.dagas19.glasses.core.direction

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val SOUND_METRES_A_SECOND = 343f
private const val LEAST_DEPTH = 0.04f

/** Where a microphone sits, in metres from the middle of the head: [x] to the right, [y] forward, [z] up. */
data class MicPlace(val x: Float, val y: Float, val z: Float) {
    /** Seconds by which a sound from [side] degrees comes later here than in the middle of the head. In the shade it goes round the head. */
    internal fun delay(side: Float): Float {
        val far = sqrt(x * x + y * y + z * z)
        if (far == 0f) return 0f
        val angle = acos((along(side) / far).coerceIn(-1f, 1f))
        val quarter = (PI / 2).toFloat()
        return (if (angle < quarter) -far * cos(angle) else far * (angle - quarter)) / SOUND_METRES_A_SECOND
    }

    internal fun along(side: Float): Float {
        val a = side * (PI / 180).toFloat()
        return x * sin(a) + y * cos(a)
    }
}

/** Microphones in one line, or nearly, hear the same from the front and from behind. */
internal fun List<MicPlace>.hearBehind(): Boolean = (0 until 180 step 4).minOf { side ->
    maxOf { it.along(side.toFloat()) } - minOf { it.along(side.toFloat()) }
} >= LEAST_DEPTH
