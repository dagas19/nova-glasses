package io.github.dagas19.glasses

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import io.github.dagas19.glasses.core.lens.Scene

/** Draws a [Scene]: green on black, nothing else. */
class SceneView(context: Context, private val letters: Paint) : View(context) {
    var scene = Scene()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    init {
        setBackgroundColor(Color.BLACK)
        isFocusable = true
        // Android's own mark for "selected" would be a green slab on the lens.
        defaultFocusHighlightEnabled = false
    }

    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width / scene.width.toFloat(), height / scene.height.toFloat())
        canvas.scale(scale, scale)
        for (stroke in scene.strokes) {
            path.rewind()
            stroke.points.forEachIndexed { i, point ->
                if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            pen.color = green(stroke.light)
            pen.strokeWidth = stroke.width
            canvas.drawPath(path, pen)
        }
        for (text in scene.texts) {
            letters.color = green(text.light)
            letters.textSize = text.size
            canvas.drawText(text.text, text.x, text.y, letters)
        }
    }

    private fun green(light: Float) = Color.argb(light, 0f, 1f, 0f)
}
