package io.github.dagas19.glasses

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import kotlin.math.atan2

/** Tells how far the head is turned, as long as it is on. */
class HeadSensor(
    context: Context,
    private val handler: Handler,
    private val out: (yaw: Float, atMs: Long) -> Unit,
) {
    private val sensors = context.getSystemService(SensorManager::class.java)

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z, w) = event.values
            out(yawOf(x, y, z, w), event.timestamp / 1_000_000)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    fun set(on: Boolean) {
        sensors.unregisterListener(listener)
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        if (on && sensor != null) sensors.registerListener(listener, sensor, STEP_US, handler)
    }

    private companion object {
        /** The direction finder works in steps of 20 ms. */
        const val STEP_US = 20_000
    }
}

/**
 * Degrees to the right from a zero that may be anywhere, -180 to 180. The four numbers turn the glasses into the room.
 * The wearer looks away from himself through the display, and that is minus z for the system.
 */
fun yawOf(x: Float, y: Float, z: Float, w: Float): Float {
    val right = -2 * (x * z + y * w)
    val ahead = -2 * (y * z - x * w)
    return Math.toDegrees(atan2(right, ahead).toDouble()).toFloat()
}
