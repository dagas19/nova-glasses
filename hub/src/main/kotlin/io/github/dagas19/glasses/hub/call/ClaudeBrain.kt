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
    internal constructor(worker: Worker, mind: Mind) : this(worker, ZonedDateTime::now, claudeCode(mind))

    private class Turn(val request: String, val out: (BrainEvent) -> Unit) {
        /** For the silence. */
        var limit: Waiting? = null

        /** For all of it. */
        var lastLimit: Waiting? = null
        var spoke = false
        var searched = false

        /** The results are not there yet. */
        var searching = false
        var error: String? = null

        fun endLimits() {
            limit?.cancel()
            lastLimit?.cancel()
        }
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
            asked = Turn(request, out).also {
                it.lastLimit = worker.after(LONGEST_MS) { tooLate(it) }
                watch(it)
            }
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
        asked?.endLimits()
        working?.endLimits()
        asked = null
        working = null
        program?.close()
        program = null
    }

    private fun drop() {
        val turn = asked ?: return
        asked = null
        turn.endLimits()
        if (working !== turn) return
        program?.write(ClaudeLine.STOP)
        turn.limit = worker.after(STOPPING_MS) { tooLate(turn) }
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
        if (asked === turn) goOn(turn, line)
        if (line.isEnd) {
            working = null
            end(turn, if (turn.spoke && !line.failed) BrainEvent.Done else BrainEvent.Failed(textFor(turn.error)))
            next()
        }
    }

    private fun goOn(turn: Turn, line: ClaudeLine) {
        if (line.goesOn) turn.searching = false
        if (line.startsSearch) {
            turn.searching = true
            // What comes after the search would stick to the words before it.
            if (turn.spoke) turn.out(BrainEvent.Words(" "))
            if (!turn.searched) turn.out(BrainEvent.Busy(SEARCHING))
            turn.searched = true
        }
        line.words?.let {
            turn.spoke = true
            turn.out(BrainEvent.Words(it))
        }
        watch(turn)
    }

    private fun gone() {
        program = null
        working?.let { end(it, BrainEvent.Failed(GONE)) }
        working = null
        next()
    }

    private fun watch(turn: Turn) {
        turn.limit?.cancel()
        turn.limit = worker.after(if (turn.searching) SEARCH_MS else SILENCE_MS) { tooLate(turn) }
    }

    /** A program that writes nothing for so long, or never comes to an end, may never answer again. */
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
        turn.endLimits()
        if (asked === turn) {
            asked = null
            turn.out(event)
        }
    }

    private fun time(): String = now().let {
        "It is ${it.format(HERE)} here (${it.zone}), ${it.withZoneSameInstant(ZoneOffset.UTC).format(UTC)} UTC."
    }

    companion object {
        /** The longest wait for the first line, and from one line to the next. Claude also writes lines while it thinks. */
        const val SILENCE_MS = 10_000L

        /** The longest silence while Claude searches the web. */
        const val SEARCH_MS = 30_000L

        /** The longest a request may take, whatever comes. */
        const val LONGEST_MS = 120_000L

        /** After a stop the program has this long to end the answer. */
        const val STOPPING_MS = 5_000L
        const val FORGET_MS = 120_000L

        const val SEARCHING = "Searching the web."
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
