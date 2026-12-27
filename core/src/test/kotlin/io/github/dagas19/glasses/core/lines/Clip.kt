package io.github.dagas19.glasses.core.lines

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.Word
import io.github.dagas19.glasses.core.speech.WordKind
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.ToGlasses
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Real engine answers and modelled places of one talk of three computer voices (testdata/lines).
 * [truth] = who really said each word, and the translation of the phrase it belongs to. The bench counts a word that
 * starts on the edge of two phrases with the one before; `bench` is that phrase, `dst` the right one.
 */
@Serializable
class Clip(val words: List<Answer>, val places: List<Place>, val truth: List<Said>) {
    @Serializable
    class Answer(val at: Long, val words: List<SavedWord>) {
        fun event() = EngineEvent.Words(words.map { Word(it.text, it.from, it.to, it.mark, it.final, it.kind, it.lang) })
    }

    @Serializable
    class SavedWord(
        val text: String,
        val from: Long? = null,
        val to: Long? = null,
        val mark: String?,
        val final: Boolean,
        val kind: WordKind,
        val lang: String?,
    )

    @Serializable
    class Said(val text: String, val voice: Int, val dst: String, val bench: String)

    companion object {
        val names = listOf("calm-quiet", "fast-quiet", "overlap-quiet", "calm-10db", "fast-10db", "overlap-10db")

        fun read(name: String): Clip =
            Json.decodeFromString(serializer(), File(System.getProperty("testdata"), "lines/$name.json").readText())
    }
}

/** A message and the moment it came out. */
class Out(val at: Long, val message: ToGlasses)

/** Plays a clip as it happened. Each place comes [placeLateMs] after its 100 ms have ended. */
fun Clip.play(placeLateMs: Long = 0, lines: LineBuilder = TalkLines()): List<Out> {
    val steps = words.map { it.at to { lines.words(it.event()) } } +
        places.map { it.at + it.ms + placeLateMs to { lines.place(it) } }
    return steps.sortedBy { it.first }.flatMap { (at, step) ->
        step()
        lines.take().map { Out(at, it) }
    }
}

/** The last state of every line with text, in order. */
fun List<ToGlasses>.lastLines(): List<Line> =
    filterIsInstance<Line>().associateBy { it.id }.values.filter { it.dst.isNotEmpty() }.sortedBy { it.id }
