package io.github.dagas19.glasses.hub.call

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What we read of the lines Claude Code writes: https://code.claude.com/docs/en/headless#stream-responses */
@Serializable
internal class ClaudeLine(
    private val type: String? = null,
    private val event: Event? = null,
    /** What went wrong. It comes in a line before the one that ends the answer. */
    val error: String? = null,
    @SerialName("is_error") val failed: Boolean = false,
) {
    @Serializable
    class Event(
        val type: String? = null,
        val delta: Delta? = null,
        @SerialName("content_block") val block: Block? = null,
    )

    @Serializable
    class Delta(val type: String? = null, val text: String? = null)

    @Serializable
    class Block(val type: String? = null, val name: String? = null)

    val words get() = event?.delta?.takeIf { it.type == "text_delta" }?.text
    val startsSearch get() = event?.block?.let { it.type == "tool_use" && it.name == WEB_SEARCH } == true

    /** Claude goes on. After a search this is the first line that comes when all results are there. */
    val goesOn get() = event?.type == "message_start"
    val isEnd get() = type == "result"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Null when it is not a line we can read. */
        fun read(line: String): ClaudeLine? = try {
            json.decodeFromString(serializer(), line)
        } catch (_: IllegalArgumentException) {
            null
        }

        fun request(text: String): String = buildJsonObject {
            put("type", "user")
            putJsonObject("message") {
                put("role", "user")
                put("content", text)
            }
        }.toString()

        /** Ends the answer that is being given. The program stays and sends the line that ends an answer. */
        val STOP: String = buildJsonObject {
            put("type", "control_request")
            put("request_id", "stop")
            putJsonObject("request") { put("subtype", "interrupt") }
        }.toString()
    }
}
