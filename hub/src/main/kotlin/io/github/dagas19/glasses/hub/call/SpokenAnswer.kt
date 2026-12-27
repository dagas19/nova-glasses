package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker

/**
 * Speaks one answer sentence by sentence while it still grows. Everything runs on [worker].
 * [out] gets small pieces of sound, and one empty piece after the last one.
 */
internal class SpokenAnswer(
    private val voice: Voice,
    private val worker: Worker,
    private val out: (ShortArray) -> Unit,
) {
    private var text = ""
    private val sentences = ArrayDeque<String>()
    private var speaking: Waiting? = null
    private var complete = false
    private var stopped = false

    fun more(words: String) {
        text += words
        while (true) {
            val end = END.find(text)?.range?.last?.plus(1) ?: break
            sentences += text.take(end)
            text = text.drop(end)
        }
        next()
    }

    fun end() {
        sentences += text
        complete = true
        next()
    }

    fun stop() {
        stopped = true
        speaking?.cancel()
    }

    private fun next() {
        if (speaking != null || stopped) return
        while (true) {
            val sentence = sentences.removeFirstOrNull() ?: break
            if (sentence.none(Char::isLetterOrDigit)) continue
            speaking = voice.say(sentence.trim()) { pcm -> worker.run { spoken(pcm) } }
            return
        }
        if (complete) out(ShortArray(0))
    }

    private fun spoken(pcm: ShortArray) {
        if (stopped) return
        for (from in pcm.indices step PIECE) out(pcm.copyOfRange(from, minOf(from + PIECE, pcm.size)))
        speaking = null
        next()
    }

    private companion object {
        /** 80 ms. */
        const val PIECE = 1_280

        /** The start of the next sentence has to be there, because "7 p.m. in Oslo" is not at its end yet. */
        val END = Regex("""[.?!…]["”’')\]]*\s+(?=[^\p{Ll}\s])|\n""")
    }
}
