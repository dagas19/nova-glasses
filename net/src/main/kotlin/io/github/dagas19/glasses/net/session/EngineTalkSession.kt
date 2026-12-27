package io.github.dagas19.glasses.net.session

import io.github.dagas19.glasses.core.lines.LineBuilder
import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.speech.EngineSetup
import io.github.dagas19.glasses.core.speech.EngineStream
import io.github.dagas19.glasses.core.speech.SpeechEngine
import io.github.dagas19.glasses.core.talk.TalkSession
import io.github.dagas19.glasses.core.wire.Hears
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Settings
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Trouble
import io.github.dagas19.glasses.net.engine.EngineTrouble
import io.github.dagas19.glasses.net.engine.Waiting
import io.github.dagas19.glasses.net.engine.Worker

/**
 * The real talk session, for the hub and later for the glasses. Everything runs on [worker], [out] is called from there.
 * Whoever sends the sound stops when nobody speaks: two minutes without any sound close the stream.
 * [heard] gets every answer of the engine as it is, also while no captions are wanted.
 */
class EngineTalkSession(
    private val engine: SpeechEngine,
    private val lines: LineBuilder,
    private val worker: Worker,
    private val clock: () -> Long,
    private val out: (ToGlasses) -> Unit,
    private val heard: (EngineEvent.Words) -> Unit = {},
) : TalkSession {
    /** Null when not listening. */
    private var setup: EngineSetup? = null
    private var captions = true

    /** What was said before the captions started is not theirs, such as the "Nova, translate" that started them. */
    private var captionsFrom = Long.MIN_VALUE
    private var isBefore = false
    private var soundTo = Long.MIN_VALUE

    /** Runs while the last words of the captions still come. */
    private var lastWords: Waiting? = null
    private var stream: EngineStream? = null

    /** The number of the newest stream. Events of an older one are skipped. */
    private var number = 0
    private var asleep = false

    private var pauseMs = 200
    private var finalizeFloorMs = 2_000
    private var lastFinish: Long? = null

    private var speaker: Int? = null
    private var spokenSinceFinish = false
    private var finishedQuiet: Long? = null

    /** The words that can still change. In steady noise no [quiet] comes, so they are finished when nothing new is heard. */
    private var openWords = ""
    private var openTimer: Waiting? = null

    private var tries = 0
    private var toldWhy: String? = null
    private var troubled = false
    private var hearsAt: Long? = null

    private var sleepTimer: Waiting? = null
    private var keepAliveTimer: Waiting? = null
    private var retryTimer: Waiting? = null

    override fun listen(l: Listen) = worker.run {
        val to = l.to
        // A lens that comes back has forgotten the trouble.
        toldWhy = null
        when {
            !l.on -> stop()
            to == null -> out(Trouble("no_language", "Choose the language you want to read."))
            else -> {
                switchCaptions(l.captions)
                listen(EngineSetup(l.from, to, l.mic))
            }
        }
    }

    private fun switchCaptions(wanted: Boolean) {
        if (wanted) {
            if (setup == null || !captions || lastWords != null) {
                lines.newTalk()
                isBefore = stream != null
                captionsFrom = if (isBefore) soundTo else Long.MIN_VALUE
            }
            lastWords?.cancel()
            lastWords = null
            captions = true
        } else if (captions && stream != null) {
            if (lastWords != null) return
            finish()
            lastWords = worker.after(LAST_WORDS_MS, ::endCaptions)
        } else {
            captions = false
        }
    }

    private fun endCaptions() {
        lastWords?.cancel()
        lastWords = null
        captions = false
    }

    private fun listen(wanted: EngineSetup) {
        if (stream != null && setup == wanted) return
        stop()
        tries = 0
        setup = wanted
        open(wanted)
    }

    override fun sound(pcm: ShortArray, atMs: Long) = worker.run {
        val setup = setup ?: return@run
        soundTo = atMs
        if (asleep) open(setup)
        stream?.let {
            it.sound(pcm, atMs)
            sleepLater()
            keepAliveLater()
        }
    }

    override fun place(p: Place) = worker.run {
        lines.place(p)
        tell()
        val now = if (p.own) WEARER else p.now
        if (now != null) {
            if (now != speaker && spokenSinceFinish) finish()
            speaker = now
            spokenSinceFinish = true
        }
    }

    /** Comes again and again while a pause lasts, so one that comes inside the floor needs no timer. */
    override fun quiet(q: Quiet) = worker.run {
        if (q.at != finishedQuiet && q.ms >= pauseMs && floorLeft() == 0L) {
            finishedQuiet = q.at
            finish()
        }
    }

    override fun set(s: Settings) = worker.run {
        s.pauseMs?.let { pauseMs = it }
        s.finalizeFloorMs?.let { finalizeFloorMs = it }
    }

    override fun close() = worker.run {
        stop()
        number++
    }

    private fun open(setup: EngineSetup) {
        val mine = ++number
        asleep = false
        spokenSinceFinish = false
        stream = engine.open(setup) { e -> worker.run { if (mine == number) on(e) } }
        sleepLater()
        keepAliveLater()
    }

    /** The last words of the stream may still come. */
    private fun stop() {
        setup = null
        asleep = false
        speaker = null
        closeStream()
    }

    private fun closeStream() {
        listOf(sleepTimer, keepAliveTimer, retryTimer, openTimer).forEach { it?.cancel() }
        openWords = ""
        stream?.close()
        stream = null
    }

    private fun on(e: EngineEvent) {
        when (e) {
            is EngineEvent.Words -> {
                if (e.words.isNotEmpty()) {
                    tries = 0
                    toldWhy = null
                    if (stream != null) sleepLater()
                    tellHears()
                }
                finishOpenWords(e)
                heard(e)
                if (captions) {
                    lines.words(withOwnMarks(sinceStart(e)))
                    tell()
                }
            }
            EngineEvent.Finished -> lastWords?.let {
                it.cancel()
                lastWords = worker.after(LATE_TRANSLATION_MS, ::endCaptions)
            }
            is EngineEvent.Failed -> if (stream != null) failed(e)
        }
    }

    /** A translation has no time and follows its words. */
    private fun sinceStart(e: EngineEvent.Words) = EngineEvent.Words(
        e.words.filter { word ->
            word.toMs?.let { isBefore = it <= captionsFrom }
            !isBefore
        },
    )

    private fun finishOpenWords(e: EngineEvent.Words) {
        val open = e.words.filter { !it.final }.joinToString("") { it.text }
        if (open == openWords) return
        openWords = open
        openTimer?.cancel()
        if (open.isNotBlank()) openTimer = worker.after(NOTHING_NEW_MS, ::finishWhenFree)
    }

    private fun finishWhenFree() {
        val left = floorLeft()
        if (left == 0L) finish() else openTimer = worker.after(left, ::finishWhenFree)
    }

    private fun tellHears() {
        val now = clock()
        if (!troubled && (!captions || now - (hearsAt ?: (now - HEARS_MS)) < HEARS_MS)) return
        troubled = false
        hearsAt = now
        out(Hears)
    }

    /** Every stream counts its speakers from 1 again, so mark "1" of the next one can be somebody else. */
    private fun withOwnMarks(e: EngineEvent.Words) =
        EngineEvent.Words(e.words.map { word -> word.copy(mark = word.mark?.let { "$number:$it" }) })

    private fun failed(e: EngineEvent.Failed) {
        closeStream()
        if (e.why != toldWhy) {
            toldWhy = e.why
            troubled = true
            out(Trouble(e.why, sentence(e.why)))
        }
        if (e.retry) {
            val wait = RETRY_MS[minOf(tries++, RETRY_MS.lastIndex)]
            retryTimer = worker.after(wait) { setup?.let(::open) }
        }
    }

    /**
     * Too many of these cut the line and mix up the speakers, so they all share one floor.
     * A change of person inside the floor is skipped: later it would cut into the next sentence.
     */
    private fun finish() {
        val stream = stream ?: return
        if (floorLeft() > 0) return
        lastFinish = clock()
        spokenSinceFinish = false
        stream.finishNow()
    }

    private fun floorLeft(): Long = lastFinish?.let { maxOf(it + finalizeFloorMs - clock(), 0) } ?: 0

    private fun sleepLater() {
        sleepTimer?.cancel()
        sleepTimer = worker.after(SLEEP_MS) {
            closeStream()
            asleep = true
            troubled = true
            out(Trouble("engine_quiet", "Nobody has spoken for 2 minutes. Translation goes on when somebody speaks."))
        }
    }

    private fun keepAliveLater() {
        keepAliveTimer?.cancel()
        keepAliveTimer = worker.after(KEEP_ALIVE_MS) {
            stream?.keepAlive()
            keepAliveLater()
        }
    }

    private fun tell() = lines.take().forEach(out)

    private companion object {
        const val WEARER = -1
        const val SLEEP_MS = 120_000L
        const val KEEP_ALIVE_MS = 10_000L
        const val HEARS_MS = 5_000L
        const val NOTHING_NEW_MS = 800L

        /** The engine needs less than a second to end a sentence. */
        const val LAST_WORDS_MS = 3_000L
        const val LATE_TRANSLATION_MS = 500L
        val RETRY_MS = listOf(500L, 1_000, 2_000, 5_000, 10_000, 30_000, 60_000)

        fun sentence(why: String) = when (why) {
            EngineTrouble.KEY -> "The key for the translation service does not work."
            EngineTrouble.LIMIT -> "Translation is out of credit."
            EngineTrouble.BUSY -> "The translation service is busy. Trying again."
            EngineTrouble.TOO_LONG -> "This talk is very long. Translation starts again now."
            EngineTrouble.OFFLINE -> "No connection to the translation service. Trying again."
            EngineTrouble.DOWN -> "The translation service has a problem. Trying again."
            EngineTrouble.REFUSED -> "The translation service cannot work with these settings."
            else -> "Translation has stopped."
        }
    }
}
