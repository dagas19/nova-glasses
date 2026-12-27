package io.github.dagas19.glasses.hub.call

import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker
import java.io.IOException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Keeps one Claude Code program running from request to request, so that the talk goes on. After [FORGET_MS] without a
 * request the program ends and with it the talk: a stranger must not hear about earlier requests.
 * All work and all events run on [worker].
 */
class ClaudeBrain internal constructor(
    private val worker: Worker,
    private val now: () -> ZonedDateTime,
    private val start: Start,
) : Brain {
    constructor(worker: Worker, model: String = "sonnet") : this(worker, ZonedDateTime::now, claudeCode(model))

    private class Turn(val request: String, val out: (BrainEvent) -> Unit) {
        var limit: Waiting? = null
        var spoke = false
        var error: String? = null
    }

    private var program: Program? = null

    /** The request that wants an answer. */
    private var asked: Turn? = null

    /** What the program works on. After a stop it is still this one until the program says it ended. */
    private var working: Turn? = null
    private var forgetting: Waiting? = null
    private var closed = false

    /** The program starts while the request is still being spoken. */
    override fun getReady() = worker.run {
        if (!closed) {
            if (program == null) launch()
            forgetLater()
        }
    }

    override fun ask(request: String, out: (BrainEvent) -> Unit) = worker.run {
        if (!closed) {
            drop()
            asked = Turn(request, out).also(::watch)
            next()
            forgetLater()
        }
    }

    private fun forgetLater() {
        forgetting?.cancel()
        forgetting = worker.after(FORGET_MS) {
            if (working != null) return@after forgetLater()
            program?.close()
            program = null
        }
    }

    override fun stop() = worker.run(::drop)

    override fun close() = worker.run {
        closed = true
        forgetting?.cancel()
        asked?.limit?.cancel()
        working?.limit?.cancel()
        asked = null
        working = null
        program?.close()
        program = null
    }

    private fun drop() {
        val turn = asked ?: return
        asked = null
        if (working === turn) program?.write(ClaudeLine.STOP) else turn.limit?.cancel()
    }

    /** Two requests at once could get one answer together, so the next one waits for the end of the one before. */
    private fun next() {
        val turn = asked ?: return
        if (working != null) return
        if (program == null) launch()
        val ready = program ?: return end(turn, BrainEvent.Failed(MISSING))
        working = turn
        ready.write(ClaudeLine.request("${time()}\n${turn.request}"))
    }

    private fun launch() {
        lateinit var started: Program
        try {
            started = start({ line -> worker.run { if (program === started) read(line) } }) {
                worker.run { if (program === started) gone() }
            }
            program = started
        } catch (_: IOException) {
            // The next request tries again, and says so when it is still missing.
        }
    }

    private fun read(text: String) {
        val turn = working ?: return
        val line = ClaudeLine.read(text) ?: return
        line.error?.let { turn.error = it }
        line.words?.let {
            turn.spoke = true
            watch(turn)
            if (asked === turn) turn.out(BrainEvent.Words(it))
        }
        if (line.isEnd) {
            working = null
            end(turn, if (turn.spoke && !line.failed) BrainEvent.Done else BrainEvent.Failed(textFor(turn.error)))
            next()
        }
    }

    private fun gone() {
        program = null
        working?.let { end(it, BrainEvent.Failed(GONE)) }
        working = null
        next()
    }

    private fun watch(turn: Turn) {
        turn.limit?.cancel()
        turn.limit = worker.after(SILENCE_MS) { tooLate(turn) }
    }

    /** A program that says nothing for so long may never answer again. */
    private fun tooLate(turn: Turn) {
        if (working === turn) {
            working = null
            program?.close()
            program = null
        }
        end(turn, BrainEvent.Failed(SLOW))
        next()
    }

    private fun end(turn: Turn, event: BrainEvent) {
        turn.limit?.cancel()
        if (asked === turn) {
            asked = null
            turn.out(event)
        }
    }

    private fun time(): String = now().let {
        "It is ${it.format(HERE)} here (${it.zone}), ${it.withZoneSameInstant(ZoneOffset.UTC).format(UTC)} UTC."
    }

    companion object {
        /** The longest wait for the first word, and from one word to the next. */
        const val SILENCE_MS = 10_000L
        const val FORGET_MS = 120_000L

        const val SLOW = "The answer takes too long. Please ask again."
        const val GONE = "Claude stopped on the Mac. Please ask again."
        const val MISSING = "Claude Code is not installed on the Mac."
        const val NOT_SIGNED_IN = "Claude is not signed in on the Mac."
        const val AT_LIMIT = "Your Claude plan is at its limit. Please try later."
        const val NO_ANSWER = "I could not answer that. Please ask again."

        private val HERE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH)
        private val UTC = DateTimeFormatter.ofPattern("EEEE HH:mm", Locale.ENGLISH)

        /** The program's own text stays out of it: it is written for somebody at a keyboard. */
        private fun textFor(error: String?) = when (error) {
            "authentication_failed", "oauth_org_not_allowed", "account_on_hold" -> NOT_SIGNED_IN
            "rate_limit", "billing_error" -> AT_LIMIT
            else -> NO_ANSWER
        }
    }
}
