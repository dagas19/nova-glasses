package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker

/**
 * Asks the [quick] brain first. When its answer starts with [MARK], the rest of it is a question for the [strong] brain,
 * and the wearer gets the answer of that one. The quick one hears of it with the next request, so that the talk goes on.
 * All work and all events run on [worker].
 */
class TwoBrains internal constructor(
    private val worker: Worker,
    private val quick: Brain,
    private val strong: Brain,
) : Brain {
    constructor(worker: Worker) : this(worker, ClaudeBrain(worker, Mind.QUICK), ClaudeBrain(worker, Mind.STRONG))

    private var newest: Turn? = null

    /** What the strong brain answered, until the quick one is told. */
    private var untold = ""
    private var forgetting: Waiting? = null

    override fun getReady() = quick.getReady()

    override fun ask(request: String, out: (BrainEvent) -> Unit) = worker.run {
        newest?.stop()
        val before = untold
        untold = ""
        val question = if (before.isBlank()) request else "$BEFORE\n$before\n\n$NOW\n$request"
        newest = Turn(request, out).also { it.ask(quick, question, it::quickSays) }
    }

    override fun stop() = worker.run {
        newest?.stop()
        newest = null
    }

    override fun close() = worker.run {
        newest = null
        forgetting?.cancel()
        quick.close()
        strong.close()
    }

    private inner class Turn(private val request: String, private val out: (BrainEvent) -> Unit) {
        private var working: Brain? = null

        /** The first words of the quick brain, as long as they may be the start of the mark, and all words behind it. */
        private var held = ""
        private var isAnswer = false
        private var isQuestion = false

        fun ask(brain: Brain, question: String, says: (BrainEvent) -> Unit) {
            working = brain
            brain.ask(question) { event -> worker.run { if (newest === this) says(event) } }
        }

        fun stop() {
            working?.stop()
        }

        fun quickSays(event: BrainEvent) = when {
            event is BrainEvent.Words && !isAnswer -> hold(event.text)
            event == BrainEvent.Done && isQuestion -> ask(strong, held.trim().ifEmpty { request }, ::strongSays)
            event == BrainEvent.Done && !isAnswer -> {
                letGo()
                out(event)
            }
            else -> out(event)
        }

        private fun strongSays(event: BrainEvent) {
            if (event is BrainEvent.Words) {
                untold += event.text
                forgetting?.cancel()
                forgetting = worker.after(ClaudeBrain.FORGET_MS) { untold = "" }
            }
            out(event)
        }

        private fun hold(words: String) {
            held += words
            if (isQuestion) return
            val start = held.trimStart()
            when {
                start.startsWith(MARK) -> {
                    isQuestion = true
                    held = start.removePrefix(MARK)
                    out(BrainEvent.Busy(THINKING))
                }
                !MARK.startsWith(start) -> letGo()
            }
        }

        private fun letGo() {
            isAnswer = true
            if (held.isNotEmpty()) out(BrainEvent.Words(held))
        }
    }

    companion object {
        const val MARK = "THINK:"
        const val THINKING = "Let me think about it."
        const val BEFORE = "The stronger Claude answered the wearer's last question with this:"
        const val NOW = "Now the wearer says:"
    }
}
