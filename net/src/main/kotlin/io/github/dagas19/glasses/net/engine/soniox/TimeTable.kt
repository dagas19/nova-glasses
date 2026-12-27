package io.github.dagas19.glasses.net.engine.soniox

import kotlin.math.abs

/**
 * Engine time = glasses time. The engine counts only the sound it got,
 * so every pause or lost piece moves its clock against the one of the glasses.
 */
internal class TimeTable {
    private class Row(val engineMs: Long, val glassesMs: Long)

    private val rows = mutableListOf<Row>()
    private var samples = 0L

    fun sound(count: Int, atMs: Long) {
        val engineMs = samples / SAMPLES_PER_MS
        val expected = start(engineMs)
        if (expected == null || abs(expected - atMs) > JITTER_MS) rows += Row(engineMs, atMs)
        samples += count
    }

    /** For a moment on the edge of a pause: the time after it. */
    fun start(engineMs: Long): Long? = glasses(engineMs, rows.lastOrNull { it.engineMs <= engineMs })

    /** For a moment on the edge of a pause: the time before it. */
    fun end(engineMs: Long): Long? = glasses(engineMs, rows.lastOrNull { it.engineMs < engineMs })

    private fun glasses(engineMs: Long, found: Row?): Long? =
        (found ?: rows.firstOrNull())?.let { it.glassesMs + engineMs - it.engineMs }

    private companion object {
        const val SAMPLES_PER_MS = 16

        /** The time stamps of the microphone are never quite even. */
        const val JITTER_MS = 20
    }
}
