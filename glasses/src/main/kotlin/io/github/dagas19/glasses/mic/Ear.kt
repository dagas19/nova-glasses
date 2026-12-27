package io.github.dagas19.glasses.mic

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.concurrent.Executor

/** What comes out of the [Ear], on its own thread. */
interface EarOut : SoundOut {
    /** [trouble] = the sentence for the wearer when it closed by itself. */
    fun microphone(open: Boolean, trouble: String?)

    /** Sound goes to the hub from now on, or it stopped because nobody speaks. */
    fun sending(on: Boolean)

    /** Which way works, why the ones before did not, and how loud it is. */
    fun log(data: JsonObject)
}

/**
 * Opens the microphone, reads it and lets it go. [thread] runs one job after the other,
 * so the old recorder is always gone before a new one opens.
 */
class Ear(
    private val recorders: Recorders,
    private val thread: Executor,
    private val clock: () -> Long,
    private val out: EarOut,
) {
    private class Session {
        @Volatile
        var wanted = true
        var told = false
    }

    private var session: Session? = null

    /** False = "Nova" may be said after hours without a voice. */
    @Volatile
    var closeWhenQuiet = true

    /** The name of the way to try first, null = the usual order. An open microphone changes over at once. */
    @Volatile
    var firstWay: String? = null

    fun open() {
        if (session?.wanted == true) return
        val new = Session()
        session = new
        thread.execute { run(new) }
    }

    fun close() {
        session?.wanted = false
    }

    private fun run(session: Session) {
        val trouble = try {
            var end: String?
            do end = listen(session) while (end == OTHER_WAY)
            end
        } catch (e: RuntimeException) {
            out.log(buildJsonObject { put("failed", e.javaClass.simpleName) })
            STOPPED
        }
        session.wanted = false
        out.microphone(open = false, trouble)
    }

    /** The answer says why it ended, null = it was asked to. */
    private fun listen(session: Session): String? {
        val refused = mutableListOf<String>()
        val wish = firstWay
        for (way in micWays.sortedBy { it.name != wish }) {
            if (!session.wanted) return null
            val recorder = try {
                recorders.open(way)
            } catch (e: RuntimeException) {
                refused += "${way.name}: ${e.message}"
                continue
            }
            recorder.use {
                if (session.wanted && !session.told) {
                    out.microphone(open = true, trouble = null)
                    session.told = true
                }
                val first = try {
                    waitForSound(it, way, session)
                } catch (e: RuntimeException) {
                    refused += "${way.name}: ${e.message}"
                    continue
                }
                if (first != null) {
                    out.log(buildJsonObject {
                        put("way", way.name)
                        putJsonArray("refused") { refused.forEach(::add) }
                    })
                    return read(it, way, first, session, wish)
                }
            }
            refused += "${way.name}: no sound"
        }
        if (!session.wanted) return null
        out.log(buildJsonObject { putJsonArray("refused") { refused.forEach(::add) } })
        return NO_SOUND
    }

    /** When the first piece with sound was heard. Silence in a real room is never exactly zero. */
    private fun waitForSound(recorder: Recorder, way: MicWay, session: Session): Long? {
        val until = clock() + TRY_MS
        while (session.wanted && clock() < until) {
            val atMs = recorder.next() ?: continue
            if (hasSound(recorder.piece, way)) return atMs
        }
        return null
    }

    private fun hasSound(piece: ShortArray, way: MicWay) =
        piece.indices.any { piece[it] != 0.toShort() && it % way.channels in way.raw }

    private fun read(recorder: Recorder, way: MicWay, first: Long, session: Session, wish: String?): String? {
        val path = SoundPath(way, first, out)
        val levels = Levels(way.channels, first)
        var sending = false
        fun take(atMs: Long) {
            val before = path.sent
            path.piece(recorder.piece, atMs)
            val sends = path.sent > before
            if (sends != sending) out.sending(sends)
            sending = sends
            levels.piece(recorder.piece, path.sent, atMs)?.let(out::log)
        }
        take(first)
        var lastPiece = clock()
        // The quiet before a translation began does not count.
        var quietBefore = 0L
        while (session.wanted) {
            if (firstWay != wish) return OTHER_WAY
            val atMs = recorder.next()
            if (atMs != null) {
                take(atMs)
                if (hasSound(recorder.piece, way) || !recorder.silenced()) lastPiece = clock()
            }
            if (clock() - lastPiece > DEAD_MS) return STOPPED
            quietBefore = if (closeWhenQuiet) minOf(quietBefore, path.quietMs) else path.quietMs
            if (path.quietMs - quietBefore >= CLOSE_AFTER_MS) return QUIET
        }
        return null
    }

    companion object {
        const val NO_SOUND = "No sound comes from the microphone."
        const val STOPPED = "The microphone stopped."
        const val QUIET = "Nobody spoke for 2 minutes, so the microphone is off."
        private const val OTHER_WAY = "other way"
        private const val TRY_MS = 1000
        private const val DEAD_MS = 2000
        private const val CLOSE_AFTER_MS = 120_000
    }
}
