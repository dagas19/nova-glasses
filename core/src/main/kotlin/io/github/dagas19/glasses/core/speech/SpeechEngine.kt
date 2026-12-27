package io.github.dagas19.glasses.core.speech

/** Turns sound into words and their translation. All sound is 16 bit, 16 kHz, one channel. */
interface SpeechEngine {
    /** [out] may be called from any thread, one call at a time. */
    fun open(setup: EngineSetup, out: (EngineEvent) -> Unit): EngineStream
}

/** [from] = languages that may be spoken, [to] = the language to read. Codes like "tl", "en". [mic] = where the sound comes from. */
data class EngineSetup(val from: List<String>, val to: String, val mic: String? = null)

interface EngineStream : AutoCloseable {
    /** [atMs] = when the first sample was heard, on the glasses' clock. */
    fun sound(pcm: ShortArray, atMs: Long)

    /** Asks for final words now, without more waiting. [EngineEvent.Finished] is the answer. */
    fun finishNow()

    /** Keeps the stream open while no sound is sent. */
    fun keepAlive()
}

/** [AS_IS] = already in the language to read, no translation follows. */
enum class WordKind { ORIGINAL, TRANSLATION, AS_IS }

/**
 * [fromMs] and [toMs] are on the glasses' clock and null when the engine gives no time, as for a translation.
 * [mark] = the engine's own name for the speaker. A word that is not [final] may still change.
 */
data class Word(
    val text: String,
    val fromMs: Long?,
    val toMs: Long?,
    val mark: String?,
    val final: Boolean,
    val kind: WordKind,
    val lang: String?,
)

sealed interface EngineEvent {
    /** New final words once, and after them all words that are not final yet, each time again. */
    data class Words(val words: List<Word>) : EngineEvent

    /** All words from before [EngineStream.finishNow] are final now. */
    data object Finished : EngineEvent

    /** The stream is over. [retry] = a new one may work. */
    data class Failed(val why: String, val retry: Boolean) : EngineEvent
}
