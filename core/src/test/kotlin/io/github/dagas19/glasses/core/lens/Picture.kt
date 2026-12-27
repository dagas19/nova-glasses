package io.github.dagas19.glasses.core.lens

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

private val font: Font = checkNotNull(Wearer::class.java.getResourceAsStream("/font/AtkinsonHyperlegibleNext-Medium.ttf"))
    .use { Font.createFont(Font.TRUETYPE_FONT, it) }

/** The widths of the font the design is made for. */
val letters = FontWidths { text, size ->
    font.deriveFont(size).getStringBounds(text, FontRenderContext(null, true, true)).width.toFloat()
}

fun shown(text: String) = font.canDisplayUpTo(text) == -1

private fun green(light: Float) = Color(0x40 / 255f * light, light, 0x5E / 255f * light)

fun Scene.draw(): BufferedImage {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val pen = image.createGraphics().apply { smooth() }
    for (stroke in strokes) {
        val path = Path2D.Float()
        stroke.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        pen.color = green(stroke.light)
        pen.stroke = BasicStroke(stroke.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        pen.draw(path)
    }
    for (text in texts) {
        pen.color = green(text.light)
        pen.font = font.deriveFont(text.size)
        pen.drawString(text.text, text.x, text.y)
    }
    pen.dispose()
    return image
}

private fun Graphics2D.smooth() {
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
}

/** Every pixel that gives light the eye can see, more than 5 %. */
fun BufferedImage.lit(): List<Pair<Int, Int>> =
    (0 until height).flatMap { y -> (0 until width).filter { x -> getRGB(x, y) shr 8 and 0xFF > 12 }.map { x -> x to y } }

private val shots = File(checkNotNull(System.getProperty("testdata"))).resolveSibling("shots")

fun BufferedImage.saveShot(name: String) {
    shots.mkdirs()
    ImageIO.write(this, "png", shots.resolve("$name.png"))
}

/** All pictures on one page, each cut to the part of the lens we use. */
fun sheet(pictures: Map<String, BufferedImage>, columns: Int = 4): BufferedImage {
    val high = 380
    val step = high + 44
    val rows = (pictures.size + columns - 1) / columns
    val image = BufferedImage(columns * 496 + 16, rows * step + 16, BufferedImage.TYPE_INT_RGB)
    val pen = image.createGraphics().apply { smooth() }
    pen.color = Color(0x16, 0x1A, 0x1D)
    pen.fillRect(0, 0, image.width, image.height)
    pen.font = font.deriveFont(20f)
    pictures.entries.forEachIndexed { i, (name, picture) ->
        val x = 16 + i % columns * 496
        val y = 16 + i / columns * step
        pen.drawImage(picture.getSubimage(0, 146, 480, high), x, y, null)
        pen.color = Color.LIGHT_GRAY
        pen.drawString(name, x, y + high + 26)
    }
    pen.dispose()
    return image
}
