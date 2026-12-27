package io.github.dagas19.glasses.net.engine.soniox

import io.github.dagas19.glasses.core.speech.EngineEvent.Failed
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.net.engine.EngineTrouble
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the engine sends: https://docs.soniox.com/api-reference/stt/websocket-api */
@Serializable
internal class SonioxAnswer(
    val type: String? = null,
    val id: Long? = null,
    @SerialName("reconnect_token") val reconnectToken: String? = null,
    @SerialName("reconnect_url") val reconnectUrl: String? = null,
    @SerialName("last_request") val lastRequest: Long? = null,
    val seq: Long? = null,
    val tokens: List<Token> = emptyList(),
    val finished: Boolean = false,
    @SerialName("error_code") val errorCode: Int? = null,
    @SerialName("error_type") val errorType: String? = null,
) {
    @Serializable
    class Token(
        val text: String,
        @SerialName("start_ms") val startMs: Long? = null,
        @SerialName("end_ms") val endMs: Long? = null,
        @SerialName("is_final") val final: Boolean = false,
        val speaker: String? = null,
        val language: String? = null,
        @SerialName("translation_status") val translation: String? = null,
    ) {
        val isMarker get() = text == FINALIZED || text == "<end>"

        fun toWord(times: TimeTable) = Word(
            text = text,
            fromMs = startMs?.let(times::start),
            toMs = endMs?.let(times::end),
            mark = speaker,
            final = final,
            kind = when (translation) {
                "original" -> WordKind.ORIGINAL
                "translation" -> WordKind.TRANSLATION
                else -> WordKind.AS_IS
            },
            lang = language,
        )
    }

    /** The engine's own text stays out of it: it may name the account. */
    fun failure(code: Int): Failed = when {
        errorType == "reconnect_failed" || errorType == "connection_replaced" -> Failed(EngineTrouble.OFFLINE, retry = true)
        code == 401 || code == 403 -> Failed(EngineTrouble.KEY, retry = false)
        code == 402 -> Failed(EngineTrouble.LIMIT, retry = false)
        code == 408 -> Failed(EngineTrouble.OFFLINE, retry = true)
        code == 413 -> Failed(EngineTrouble.TOO_LONG, retry = true)
        code == 429 -> Failed(EngineTrouble.BUSY, retry = true)
        code >= 500 -> Failed(EngineTrouble.DOWN, retry = true)
        else -> Failed(EngineTrouble.REFUSED, retry = false)
    }

    companion object {
        const val FINALIZED = "<fin>"

        private val json = Json { ignoreUnknownKeys = true }

        /** Null when it is not an answer we can read. */
        fun read(text: String): SonioxAnswer? = try {
            json.decodeFromString(serializer(), text)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
