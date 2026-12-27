package io.github.dagas19.glasses.hub.browser

import io.github.dagas19.glasses.core.lens.Move
import io.github.dagas19.glasses.core.lens.Scene
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the page tells the hub, as JSON with the type in `t`. Sound comes beside it as binary frames. */
@Serializable
internal sealed interface FromPage {
    /** Comes first. [id] stays the same when the same page connects again. [saved] = what [ToPage.Save] kept. */
    @Serializable
    @SerialName("start")
    data class Start(val id: String, val saved: Map<String, String>) : FromPage

    @Serializable
    @SerialName("move")
    data class Moved(val move: Move) : FromPage

    /** The computer's microphone is open or closed now. [trouble] = why it could not open. */
    @Serializable
    @SerialName("microphone")
    data class Microphone(val open: Boolean, val trouble: String? = null) : FromPage

    /** Nobody has spoken for [ms]. [at] = when the last voice ended, on the page's clock like the sound. */
    @Serializable
    @SerialName("quiet")
    data class Quiet(val at: Long, val ms: Int) : FromPage

    @Serializable
    @SerialName("sample")
    data class Sample(val play: Boolean) : FromPage
}

@Serializable
internal sealed interface ToPage {
    /** [microphoneMissing] = why the microphone button cannot work, null when it can. */
    @Serializable
    @SerialName("about")
    data class About(val microphoneMissing: String?) : ToPage

    /** [widths] = how wide each text of the scene must become, in the same order. */
    @Serializable
    @SerialName("picture")
    data class Picture(val scene: Scene, val widths: List<Float>) : ToPage

    @Serializable
    @SerialName("display")
    data class Display(val on: Boolean) : ToPage

    @Serializable
    @SerialName("brightness")
    data class Brightness(val level: Float) : ToPage

    @Serializable
    @SerialName("save")
    data class Save(val name: String, val value: String) : ToPage

    @Serializable
    @SerialName("microphone")
    data class Microphone(val open: Boolean) : ToPage

    @Serializable
    @SerialName("sample")
    data class Sample(val playing: Boolean) : ToPage

    /** The same lens is open in a newer page. This one must not connect again. */
    @Serializable
    @SerialName("replaced")
    data object Replaced : ToPage
}

private val pageJson = Json {
    classDiscriminator = "t"
    encodeDefaults = true
}

internal fun ToPage.toJson(): String = pageJson.encodeToString(ToPage.serializer(), this)

/** A broken message throws an [IllegalArgumentException]. */
internal fun readFromPage(text: String): FromPage = pageJson.decodeFromString(FromPage.serializer(), text)
