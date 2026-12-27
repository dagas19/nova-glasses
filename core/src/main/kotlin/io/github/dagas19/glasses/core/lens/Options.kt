package io.github.dagas19.glasses.core.lens

import kotlin.math.abs

internal enum class CaptionSize(val shown: String, val size: Float, val step: Float) {
    SMALL("Small", 34f, 45f),
    NORMAL("Normal", 42f, 54f),
    LARGE("Large", 52f, 66f),
    ;

    companion object {
        fun near(size: Int) = entries.minBy { abs(it.size - size) }
    }
}

private val languages = linkedMapOf("en" to "English", "lt" to "Lithuanian", "no" to "Norwegian", "tl" to "Tagalog")
private const val ANY = "any"

internal const val BRIGHTEST = 15

internal enum class Option(val shown: String) {
    NOVA("Nova"), FROM("From"), TO("Into"), SIZE("Text size"), BRIGHTNESS("Brightness")
}

/** What the wearer can set on the glasses. */
internal class Options(saved: Map<String, String>) {
    /** Nova is listened for by her name. */
    var nova = saved["nova"] != "off"
        private set
    private var from = saved["from"]?.takeIf { it in languages } ?: ANY
    private var to = saved["to"]?.takeIf { it in languages } ?: "en"
    var size = saved["captionSize"]?.toIntOrNull()?.let(CaptionSize::near) ?: CaptionSize.NORMAL
    var brightness = saved["brightness"]?.toIntOrNull()?.coerceIn(1, BRIGHTEST) ?: 7
        private set

    val toShown get() = languages.getValue(to)

    /** The language to read may be spoken too. Empty = the engine finds out by itself. */
    val spoken get() = if (from == ANY) emptyList() else listOf(from, to).distinct()
    val read get() = to

    fun shown(o: Option): String = when (o) {
        Option.NOVA -> if (nova) "On" else "Off"
        Option.FROM -> languages[from] ?: "Any language"
        Option.TO -> toShown
        Option.SIZE -> size.shown
        Option.BRIGHTNESS -> "$brightness of $BRIGHTEST"
    }

    fun save(o: Option): LensEffect.Save = when (o) {
        Option.NOVA -> LensEffect.Save("nova", if (nova) "on" else "off")
        Option.FROM -> LensEffect.Save("from", from)
        Option.TO -> LensEffect.Save("to", to)
        Option.SIZE -> LensEffect.Save("captionSize", size.size.toInt().toString())
        Option.BRIGHTNESS -> LensEffect.Save("brightness", brightness.toString())
    }

    /** One [step] on, 1 or -1. False at the end of the scale. */
    fun change(o: Option, step: Int): Boolean {
        when (o) {
            Option.NOVA -> nova = neighbour(listOf(false, true), nova, step) ?: return false
            Option.FROM -> from =neighbour(listOf(ANY) + languages.keys, from, step) ?: return false
            Option.TO -> to = neighbour(languages.keys.toList(), to, step) ?: return false
            Option.SIZE -> size = neighbour(CaptionSize.entries, size, step) ?: return false
            Option.BRIGHTNESS -> brightness = neighbour((1..BRIGHTEST).toList(), brightness, step) ?: return false
        }
        return true
    }
}

internal fun <T> neighbour(all: List<T>, now: T, step: Int): T? = all.getOrNull(all.indexOf(now) + step)
