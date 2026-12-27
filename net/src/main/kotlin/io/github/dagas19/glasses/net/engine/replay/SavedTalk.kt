package io.github.dagas19.glasses.net.engine.replay

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** [atMs] and the times of all words count from the start of the talk. */
data class SavedEvent(val atMs: Long, val event: EngineEvent)

/** The file format of `testdata/engine`: one event in each row, as JSON. */
object SavedTalk {
    fun read(text: String): List<SavedEvent> =
        text.lines().filter { it.isNotBlank() }.map { Json.decodeFromString(Row.serializer(), it).toEvent() }

    @Serializable
    private class Row(
        val at: Long,
        val words: List<SavedWord>? = null,
        val finished: Boolean = false,
        val failed: String? = null,
        val retry: Boolean = false,
    ) {
        fun toEvent() = SavedEvent(
            at,
            when {
                words != null -> EngineEvent.Words(words.map { it.toWord() })
                failed != null -> EngineEvent.Failed(failed, retry)
                finished -> EngineEvent.Finished
                else -> throw IllegalArgumentException("the row at $at says nothing")
            },
        )
    }

    @Serializable
    private class SavedWord(
        val text: String,
        val from: Long? = null,
        val to: Long? = null,
        val mark: String? = null,
        val final: Boolean = false,
        val kind: WordKind = WordKind.ORIGINAL,
        val lang: String? = null,
    ) {
        fun toWord() = Word(text, from, to, mark, final, kind, lang)
    }
}

/** All times of this event moved by [ms]. */
internal fun EngineEvent.movedBy(ms: Long): EngineEvent = when (this) {
    is EngineEvent.Words -> EngineEvent.Words(words.map { it.copy(fromMs = it.fromMs?.plus(ms), toMs = it.toMs?.plus(ms)) })
    else -> this
}
