package io.github.dagas19.glasses

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import io.github.dagas19.glasses.core.lens.FontWidths
import io.github.dagas19.glasses.core.lens.LENS_FONT

/** Measures and draws with the same settings, so a row ends where the lens thought it would. */
class Letters(assets: AssetManager) : FontWidths {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.createFromAsset(assets, LENS_FONT)
    }

    override fun width(text: String, size: Float): Float {
        paint.textSize = size
        return paint.measureText(text)
    }
}
