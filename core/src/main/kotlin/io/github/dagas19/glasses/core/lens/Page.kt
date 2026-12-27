package io.github.dagas19.glasses.core.lens

import kotlin.math.exp
import kotlin.math.sin

/**
 * The places and sizes all screens share. Everything rests on [FLOOR] and [BASE] and grows upward, up to [TOP].
 * The wearer moves the whole picture up or down to where the eye sees all of it.
 */
internal object Look {
    const val LEFT = 24f
    const val RIGHT = 456f
    const val ROOM = RIGHT - LEFT

    /** The status row: time, temperature, battery. */
    const val TOP = 240f

    /** The bottom row: what this is, and what a tap does now. */
    const val FLOOR = 496f

    /** The last row above it. */
    const val BASE = 448f

    const val BIG = 84f
    const val SAY = 40f
    const val BODY = 32f
    const val STATUS = 28f
    const val SMALL = 26f

    const val FULL = 1f
    const val REST = 0.9f
    const val OLD = 0.74f
    const val TRACK = 0.3f
}

/** Collects one [Scene]. */
internal class Page(val widths: FontWidths) {
    private val texts = mutableListOf<Scene.Text>()
    private val strokes = mutableListOf<Scene.Stroke>()
    private var wordEnd = 0f

    /** [lift] = how far up the whole picture goes. */
    fun scene(lift: Float) = Scene(
        texts = texts.map { it.copy(y = it.y - lift) },
        strokes = strokes.map { line -> line.copy(points = line.points.map { it.copy(y = it.y - lift) }) },
    )

    fun text(x: Float, y: Float, size: Float, words: String, light: Float = Look.FULL) {
        // Big letters bring some empty space on their left; without it they stand on the same edge as the small ones.
        texts += Scene.Text(if (size == Look.BIG) x - 4 else x, y, size, words, light)
    }

    /** Ends at [x]. */
    fun textTo(x: Float, y: Float, size: Float, words: String, light: Float = Look.FULL) {
        texts += Scene.Text(x - widths.width(words, size), y, size, words, light)
    }

    fun stroke(vararg points: Pair<Float, Float>, width: Float = 2f, light: Float = Look.FULL) {
        strokes += Scene.Stroke(points.map { (x, y) -> Scene.Point(x, y) }, width, light)
    }

    fun dot(x: Float, y: Float, size: Float, light: Float = Look.FULL) =
        stroke(x - 0.25f to y, x + 0.25f to y, width = size, light = light)

    fun foot(word: String, hint: String, act: Boolean = false) {
        val size = if (act) Look.BODY else Look.SMALL
        val light = if (act) Look.FULL else Look.REST
        if (word.isNotEmpty()) text(Look.LEFT, Look.FLOOR, size, word, light)
        wordEnd = Look.LEFT + widths.width(word, size)
        if (hint.isNotEmpty()) textTo(Look.RIGHT, Look.FLOOR, size, hint, light)
    }

    /** Drawn while the microphone is open, and never else. A long word in the bottom row moves it to the right. */
    fun wave() {
        val middle = if (wordEnd < WAVE_MIDDLE - WAVE_HALF) WAVE_MIDDLE else Look.RIGHT - WAVE_HALF
        strokes += Scene.Stroke(wavePoints.map { Scene.Point(middle + it.x, it.y) })
    }

    fun rows(rows: List<String>, last: Float, size: Float, step: Float, light: Float = Look.FULL) {
        rows.forEachIndexed { i, row -> text(Look.LEFT, last - step * (rows.lastIndex - i), size, row, light) }
    }

    companion object {
        const val WAVE_MIDDLE = 225f
        const val WAVE_HALF = 36
        const val WAVE_Y = 490f

        private val wavePoints = (-WAVE_HALF..WAVE_HALF step 2).map {
            val height = 9 * exp(-(it / 26f) * (it / 26f))
            Scene.Point(it.toFloat(), WAVE_Y + height * (0.75f * sin(it / 4.4f) + 0.35f * sin(it / 2.6f + 1)))
        }
    }
}
