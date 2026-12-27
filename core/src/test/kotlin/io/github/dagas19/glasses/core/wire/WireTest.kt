package io.github.dagas19.glasses.core.wire

import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class WireTest {
    private fun examples(folder: String): Map<String, String> {
        val files = File(System.getProperty("testdata"), "wire/v1/$folder").listFiles().orEmpty()
        return files.associate { it.nameWithoutExtension to it.readText() }
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `every example to the hub is read and written back equal`() {
        val examples = examples("to-hub")
        assertEquals(typesOf(ToHub.serializer()).elementNames.toSet(), examples.keys)
        examples.forEach { (name, text) -> assertEquals(name, json(text), json(WireReader.toHub(text)!!.toJson())) }
    }

    @Test
    fun `every example to the glasses is read and written back equal`() {
        val examples = examples("to-glasses")
        assertEquals(typesOf(ToGlasses.serializer()).elementNames.toSet(), examples.keys)
        examples.forEach { (name, text) -> assertEquals(name, json(text), json(WireReader.toGlasses(text)!!.toJson())) }
    }

    @Test
    fun `every binary example has the size and the head it names`() {
        val examples = examples("binary")
        assertEquals(setOf("sound"), examples.keys)
        examples.values.map(::json).forEach { twin ->
            val size = twin.getValue("bytes").jsonPrimitive.int
            val kind = FrameKind.entries.single { it.code.toInt() == twin.getValue("kind").jsonPrimitive.int }
            val number = twin.getValue("n").jsonPrimitive.int
            val at = twin.getValue("at").jsonPrimitive.long
            val bytes = Frame(kind, number, at, ByteArray(size) { it.toByte() }).toBytes()
            assertEquals(size + 14, bytes.size)

            val back = Frame.read(bytes)!!
            assertEquals(listOf(kind, number, at), listOf(back.kind, back.number, back.atMs))
            assertArrayEquals(bytes, back.toBytes())
        }
    }

    @Test
    fun `the bytes of a sound frame stand in the agreed places`() {
        val bytes = Frame.sound(0x01020304, 0x05060708, shortArrayOf(1, -2)).toBytes()
        assertArrayEquals(byteArrayOf(1, 0, 1, 2, 3, 4, 0, 0, 0, 0, 5, 6, 7, 8, 1, 0, -2, -1), bytes)
        assertArrayEquals(shortArrayOf(1, -2), Frame.read(bytes)!!.pcm())
    }

    @Test
    fun `unknown fields are skipped, also deep inside`() {
        val text = """{"t":"who","new":{"a":1},"people":[{"id":2,"label":"B","place":2,"sure":true,"age":7}]}"""
        assertEquals(Who(listOf(Person(2, "B", 2, true))), WireReader.toGlasses(text))
    }

    @Test
    fun `unknown types are skipped`() {
        assertNull(WireReader.toHub("""{"t":"dance","at":1}"""))
        assertNull(WireReader.toGlasses("""{"at":1}"""))
        assertNull(Frame.read(ByteArray(20) { 9 }))
    }

    @Test
    fun `a broken message is an error`() {
        assertThrows(IllegalArgumentException::class.java) { WireReader.toHub("no json") }
        assertThrows(IllegalArgumentException::class.java) { WireReader.toHub("[1]") }
        assertThrows(IllegalArgumentException::class.java) { WireReader.toHub("""{"t":"pong","at":1}""") }
        assertThrows(IllegalArgumentException::class.java) { Frame.read(ByteArray(13)) }
    }

    @Test
    fun `a person we are not sure of has no id on the wire`() {
        val text = Line(1, null, "", "Hello", 5, true).toJson()
        assertEquals(json("""{"t":"line","id":1,"src":"","dst":"Hello","at":5,"open":true}"""), json(text))
    }
}
