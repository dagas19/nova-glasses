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

    /** Which way works, and why the ones before did not. */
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
    }

    private var session: Session? = null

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
            listen(session)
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
        var told = false
        for (way in micWays) {
            if (!session.wanted) return null
            val recorder = try {
                recorders.open(way)
            } catch (e: RuntimeException) {
                refused += "${way.name}: ${e.message}"
                continue
            }
            recorder.use {
                if (!told) out.microphone(open = true, trouble = null)
                told = true
                val first = waitForSound(it, way, session)
                if (first != null) {
                    out.log(buildJsonObject {
                        put("way", way.name)
                        putJsonArray("refused") { refused.forEach(::add) }
                    })
                    return read(it, way, first, session)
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

    private fun read(recorder: Recorder, way: MicWay, first: Long, session: Session): String? {
        val path = SoundPath(way, first, out)
        path.piece(recorder.piece, first)
        var lastPiece = clock()
        while (session.wanted) {
            val atMs = recorder.next()
            if (atMs != null) {
                path.piece(recorder.piece, atMs)
                if (hasSound(recorder.piece, way) || !recorder.silenced()) lastPiece = clock()
            }
            if (clock() - lastPiece > DEAD_MS) return STOPPED
            if (path.quietMs >= CLOSE_AFTER_MS) return QUIET
        }
        return null
    }

    companion object {
        const val NO_SOUND = "No sound comes from the microphone."
        const val STOPPED = "The microphone stopped."
        const val QUIET = "Nobody spoke for 2 minutes, so the microphone is off."
        private const val TRY_MS = 1000
        private const val DEAD_MS = 2000
        private const val CLOSE_AFTER_MS = 120_000
    }
}
