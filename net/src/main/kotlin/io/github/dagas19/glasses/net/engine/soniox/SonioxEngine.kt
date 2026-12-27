package io.github.dagas19.glasses.net.engine.soniox

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.EngineStream
import io.github.dagas19.glasses.core.speech.SpeechEngine
import io.github.dagas19.glasses.net.engine.Worker
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/** Soniox real-time speech to text with translation: https://docs.soniox.com/stt/rt/real-time-transcription */
class SonioxEngine(
    private val key: String,
    private val client: OkHttpClient,
    private val worker: Worker,
    private val url: String = "wss://stt-rt.soniox.com/transcribe-websocket",
) : SpeechEngine {
    init {
        require(key.isNotEmpty() && key.all { it in '!'..'~' }) { "the Soniox key is empty or holds a space, a line end or a strange letter" }
    }

    override fun open(setup: EngineSetup, out: (EngineEvent) -> Unit): EngineStream =
        SonioxStream(client, ::request, startMessage(setup), worker, out).also { stream -> worker.run { stream.start(url) } }

    /** A reconnect has no start message, so the key goes with every connection. */
    private fun request(url: String): Request =
        Request.Builder().url(url).header("Authorization", "Bearer $key").build()

    private fun startMessage(setup: EngineSetup): String = buildJsonObject {
        put("model", "stt-rt-v6")
        put("audio_format", "pcm_s16le")
        put("sample_rate", 16_000)
        put("num_channels", 1)
        if (setup.from.isNotEmpty()) {
            putJsonArray("language_hints") { setup.from.distinct().forEach { add(JsonPrimitive(it)) } }
        }
        // Else a quiet "Nova" is written as "never".
        putJsonObject("context") { putJsonArray("terms") { add(JsonPrimitive("Nova")) } }
        put("enable_language_identification", true)
        put("enable_speaker_diarization", true)
        put("enable_endpoint_detection", false)
        put("enable_reconnect", true)
        putJsonObject("translation") {
            put("type", "one_way")
            put("target_language", setup.to)
        }
    }.toString()
}
