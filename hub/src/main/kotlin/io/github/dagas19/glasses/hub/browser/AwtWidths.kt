package io.github.dagas19.glasses.hub.browser

import io.github.dagas19.glasses.core.lens.FontWidths
import io.github.dagas19.glasses.core.lens.LENS_FONT
import java.awt.Font
import java.awt.font.FontRenderContext

/** Measured here and not on the page, so that a row breaks and ends at the same place in every browser. */
object AwtWidths : FontWidths {
    init {
        // Without it a Mac shows a second program in its dock.
        System.setProperty("java.awt.headless", "true")
    }

    private val letters = checkNotNull(FontWidths::class.java.getResourceAsStream("/$LENS_FONT"))
        .use { Font.createFont(Font.TRUETYPE_FONT, it) }
    private val others = Font(Font.SANS_SERIF, Font.PLAIN, 1)
    private val exact = FontRenderContext(null, true, true)

    override fun width(text: String, size: Float): Float {
        var width = 0.0
        var at = 0
        while (at < text.length) {
            val ours = letters.canDisplay(text.codePointAt(at))
            var end = at
            while (end < text.length && letters.canDisplay(text.codePointAt(end)) == ours) end = text.offsetByCodePoints(end, 1)
            width += (if (ours) letters else others).deriveFont(size).getStringBounds(text, at, end, exact).width
            at = end
        }
        return width.toFloat()
    }
}
