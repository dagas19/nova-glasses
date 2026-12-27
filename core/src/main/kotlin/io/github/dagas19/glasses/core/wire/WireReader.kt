package io.github.dagas19.glasses.core.wire

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val TYPE = "t"

private val wireJson = Json {
    classDiscriminator = TYPE
    ignoreUnknownKeys = true
    explicitNulls = false
}

fun ToHub.toJson(): String = wireJson.encodeToString(ToHub.serializer(), this)

fun ToGlasses.toJson(): String = wireJson.encodeToString(ToGlasses.serializer(), this)

/**
 * Reads what the other side sends. What a newer version added is skipped: an unknown message is null.
 * What is broken (no JSON, a needed field missing) throws an [IllegalArgumentException].
 */
object WireReader {
    fun toHub(text: String): ToHub? = read(ToHub.serializer(), text)

    fun toGlasses(text: String): ToGlasses? = read(ToGlasses.serializer(), text)

    private fun <T : Any> read(all: KSerializer<T>, text: String): T? {
        val message = wireJson.parseToJsonElement(text).jsonObject
        val type = message[TYPE]?.jsonPrimitive?.content
        return if (type in typesOf(all).elementNames) wireJson.decodeFromJsonElement(all, message) else null
    }
}

/** A sealed type describes itself as two elements: the name of the type, then one entry for each type. */
internal fun typesOf(all: KSerializer<*>): SerialDescriptor = all.descriptor.getElementDescriptor(1)
