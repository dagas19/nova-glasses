package io.github.dagas19.glasses.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/** What a page wants to show, as plain data, so pages can be checked without glasses. */
class Scene(val width: Int, val height: Int, val measure: (String, Float) -> Float) {
    data class Text(val x: Float, val y: Float, val size: Float, val text: String)
    data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    val texts = mutableListOf<Text>()
    val lines = mutableListOf<Line>()

    /** [y] is the line the letters stand on. */
    fun text(y: Int, text: String, size: Int = BODY, x: Int = LEFT) {
        texts += Text(x.toFloat(), y.toFloat(), size.toFloat(), text)
    }

    fun line(x1: Int, y1: Int, x2: Int, y2: Int) {
        lines += Line(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat())
    }

    fun title(text: String) = text(188, text, TITLE)

    /** One row each, cut to the width. */
    fun rows(y: Int, rows: List<String>, step: Int = 27) =
        rows.forEachIndexed { i, row -> text(y + i * step, cut(row)) }

    /** Long text broken into rows. */
    fun block(y: Int, text: String, size: Int = BODY) =
        wrap(text, size).forEachIndexed { i, row -> text(y + i * (size + 6), row, size) }

    /** What to do now: always the same place, just above the footer. */
    fun now(text: String) {
        val rows = wrap(text, BODY)
        line(LEFT, 482 - rows.size * 27 - 2, RIGHT, 482 - rows.size * 27 - 2)
        rows.forEachIndexed { i, row -> text(476 - (rows.size - 1 - i) * 27, row) }
    }

    fun footer(text: String) = text(506, text)

    private fun wrap(text: String, size: Int): List<String> {
        val rows = mutableListOf<String>()
        for (word in text.split(" ")) {
            val longer = if (rows.isEmpty()) word else rows.last() + " " + word
            if (rows.isNotEmpty() && measure(longer, size.toFloat()) <= RIGHT - LEFT) {
                rows[rows.lastIndex] = longer
            } else {
                rows += word
            }
        }
        return rows
    }

    private fun cut(text: String): String {
        if (measure(text, BODY.toFloat()) <= RIGHT - LEFT) return text
        var end = text.length
        while (end > 0 && measure(text.take(end) + "...", BODY.toFloat()) > RIGHT - LEFT) end--
        return text.take(end) + "..."
    }

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 640
        const val LEFT = 16
        const val RIGHT = 464
        const val BODY = 22
        const val TITLE = 28
    }
}

/** Draws a [Scene]: green on black, nothing else. */
@SuppressLint("ViewConstructor")
class SceneView(context: Context, private val fill: (Scene) -> Unit) : View(context) {
    /** The edges page needs the real pixels, all others fit a 480x640 sheet. */
    var realPixels = false
    val fontCanShow: (String) -> Boolean = { paint.hasGlyph(it) }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
        strokeWidth = 2f
        typeface = Typeface.DEFAULT
    }

    init {
        setBackgroundColor(Color.BLACK)
        isFocusable = true
        defaultFocusHighlightEnabled = false
    }

    override fun onDraw(canvas: Canvas) {
        val scene = if (realPixels) {
            Scene(width, height, ::measure)
        } else {
            val scale = minOf(width / Scene.WIDTH.toFloat(), height / Scene.HEIGHT.toFloat())
            canvas.scale(scale, scale)
            Scene(Scene.WIDTH, Scene.HEIGHT, ::measure)
        }
        fill(scene)
        for (line in scene.lines) canvas.drawLine(line.x1, line.y1, line.x2, line.y2, paint)
        for (text in scene.texts) {
            paint.textSize = text.size
            canvas.drawText(text.text, text.x, text.y, paint)
        }
    }

    private fun measure(text: String, size: Float): Float {
        paint.textSize = size
        return paint.measureText(text)
    }
}
