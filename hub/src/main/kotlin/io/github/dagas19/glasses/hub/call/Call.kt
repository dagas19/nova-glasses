package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.wire.Do
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker

/**
 * One wearer's call to Nova: finds the requests in what is said around the lens, and shows and speaks the answers.
 * Calls may come from any thread and never wait. Everything runs on [worker], also [out] and [sound].
 * The ids count up from [firstId], which must be higher than all ids this lens ever got.
 */
class Call(
    private val brain: Brain,
    private val voice: Voice,
    private val worker: Worker,
    private val clock: () -> Long,
    firstId: Int,
    private val out: (ToGlasses) -> Unit,
    private val sound: (number: Int, pcm: ShortArray) -> Unit,
) : AutoCloseable {
    private var wake = WakeWord()
    private val sentences = Sentences()
    private var pause: Waiting? = null
    private var pauseIsOver = false

    private var nextId = firstId
    private var newest: Exchange? = null

    fun newTalk() = worker.run {
        wake = WakeWord()
        sentences.clear()
        pause?.cancel()
    }

    fun heard(e: EngineEvent.Words) = worker.run {
        val before = sentences.rest
        val ended = sentences.add(e.words)
        ended.forEach { listen(it, finished = true) }
        when {
            ended.isNotEmpty() || sentences.rest != before -> {
                listen(sentences.rest, finished = false)
                waitForPause()
            }
            pauseIsOver && !sentences.canChange -> endSentence()
        }
    }

    /** The sound of [id] was played to its end, or the wearer [stopped] it. Then only the name starts something new. */
    fun ended(id: Int, stopped: Boolean) = worker.run {
        val exchange = newest?.takeIf { it.id == id && !it.over } ?: return@run
        // A lens that lost the line has played only what it had. The rest of the answer still comes.
        if (!stopped && !exchange.soundIsOver) {
            exchange.playedEarly = true
            return@run
        }
        exchange.stop()
        if (exchange.named && !stopped) wake.answered(clock())
    }

    /** The lens is connected again and may have missed something. */
    fun cameBack() = worker.run { newest?.tellAgain() }

    override fun close() = worker.run {
        pause?.cancel()
        newest?.stop()
        brain.close()
    }

    private fun waitForPause() {
        pause?.cancel()
        pauseIsOver = false
        if (sentences.rest.isBlank()) return
        pause = worker.after(PAUSE_MS) {
            pauseIsOver = true
            if (sentences.canChange) pause = worker.after(LOST_MS, ::endSentence) else endSentence()
        }
    }

    private fun endSentence() {
        pause?.cancel()
        pauseIsOver = false
        listen(sentences.end(), finished = true)
    }

    private fun listen(text: String, finished: Boolean) {
        if (text.none(Char::isLetterOrDigit)) return
        val calling = newest?.takeIf { it.isCalling }
        when (val heard = wake.heard(text, finished, clock())) {
            is Heard.Calling -> (calling ?: begin().also { brain.getReady() }).calls(heard.soFar)
            is Heard.Request -> (calling ?: begin()).asks(heard)
            null -> calling?.giveUp()
        }
    }

    private fun begin(): Exchange {
        newest?.stop()
        return Exchange(nextId++).also { newest = it }
    }

    /** One request and its answer. */
    private inner class Exchange(val id: Int) {
        private var ask = ""
        private var say = ""
        private var done = false
        var soundIsOver = false
            private set

        /** The lens will not say again that it is ready. */
        var playedEarly = false
        private var limit: Waiting? = null
        private var next: Waiting? = null
        private var told: Nova? = null
        private var toldAt = clock() - STEP_MS
        private val spoken = SpokenAnswer(voice, worker) { pcm ->
            soundIsOver = pcm.isEmpty()
            sound(id, pcm)
            if (soundIsOver && playedEarly) ended(id, stopped = false)
        }

        private val guard = AddressGuard()

        /** It went to the brain. */
        private var asked = false

        /** It went to the brain because the name was said. */
        var named = false
            private set

        /** Nothing more comes, and nothing is told again. */
        var over = false
            private set

        val isCalling get() = !asked && !over

        fun calls(soFar: String) {
            ask = soFar
            limit?.cancel()
            limit = worker.after(NOTHING_MS, ::giveUp)
            show()
        }

        fun asks(request: Heard.Request) {
            ask = request.text
            limit?.cancel()
            val command = commandIn(ask)
            if (command != null) {
                giveUp()
                return out(Do(command))
            }
            asked = true
            named = request.named
            show()
            brain.ask(ask) { event -> worker.run { if (!over) on(event) } }
        }

        /** It was not meant for Nova, or needs no answer. */
        fun giveUp() {
            finish()
            stop()
        }

        fun stop() {
            if (over) return
            over = true
            limit?.cancel()
            next?.cancel()
            spoken.stop()
            if (asked && !done) brain.stop()
        }

        fun tellAgain() {
            if (over || clock() - toldAt > AGAIN_MS) return
            told?.let(out)
            if (soundIsOver) sound(id, ShortArray(0))
        }

        private fun on(event: BrainEvent) = when (event) {
            is BrainEvent.Words -> answer(guard.add(event.text))
            is BrainEvent.Failed -> {
                answer(guard.end())
                answer(if (say.isBlank()) event.text else "\n${event.text}")
                end()
            }
            BrainEvent.Done -> {
                answer(guard.end())
                end()
            }
        }

        private fun answer(words: String) {
            say = (say + words).trimStart()
            show()
            spoken.more(words)
        }

        private fun end() {
            finish()
            spoken.end()
        }

        private fun finish() {
            done = true
            next?.cancel()
            tell()
        }

        private fun show() {
            if (next != null) return
            val early = toldAt + STEP_MS - clock()
            if (early <= 0) return tell()
            next = worker.after(early) {
                next = null
                tell()
            }
        }

        private fun tell() {
            val news = Nova(id, ask, say, done)
            if (news == told) return
            told = news
            toldAt = clock()
            out(news)
        }
    }

    companion object {
        /** Without a new word for this long a sentence is over. */
        const val PAUSE_MS = 1_000L

        /** After this long the engine will not say any more if the last words were right. */
        const val LOST_MS = 4_000L

        /** After the name alone somebody has this long to say what he wants. */
        const val NOTHING_MS = WakeWord.OPEN_MS
        const val STEP_MS = 100L

        /** An answer that is older is not told again to a lens that comes back. */
        const val AGAIN_MS = 30_000L

        private val COMMANDS = mapOf(
            "translate" to "translate",
            "start translating" to "translate",
            "translate this" to "translate",
            "stop" to "stop",
            "stop translating" to "stop",
            "stop translation" to "stop",
        )
        private val BETWEEN_WORDS = Regex("""[^\p{L}\p{N}]+""")

        private fun commandIn(request: String): String? {
            val words = request.lowercase().split(BETWEEN_WORDS).filter { it.isNotEmpty() }
            return COMMANDS[words.joinToString(" ").removePrefix("please ").removeSuffix(" please")]
        }
    }
}
