package io.github.dagas19.glasses.core.lens

import kotlinx.serialization.Serializable

/**
 * One whole picture for the lens as plain data. The glasses and the browser draw it the same way: green on black.
 * Two equal scenes look the same, so there is no need to draw again.
 * `light` goes from 0 (dark) to 1 (full).
 */
@Serializable
data class Scene(
    val width: Int = WIDTH,
    val height: Int = HEIGHT,
    val texts: List<Text> = emptyList(),
    val strokes: List<Stroke> = emptyList(),
) {
    /** One row. [x] is its left edge, [y] the line the letters stand on. */
    @Serializable
    data class Text(val x: Float, val y: Float, val size: Float, val text: String, val light: Float = 1f)

    /** A line through all [points], with round ends and corners. */
    @Serializable
    data class Stroke(val points: List<Point>, val width: Float = 2f, val light: Float = 1f)

    @Serializable
    data class Point(val x: Float, val y: Float)

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 640
    }
}

/** The font of every scene, a file in the resources of core. Letters it does not have come from the system's font. */
const val LENS_FONT = "font/AtkinsonHyperlegibleNext-Medium.ttf"

/** How wide letters are, so that rows break at the same place on the lens, in the browser and in tests. */
fun interface FontWidths {
    fun width(text: String, size: Float): Float
}
