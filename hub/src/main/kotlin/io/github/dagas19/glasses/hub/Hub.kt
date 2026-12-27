package io.github.dagas19.glasses.hub

import io.github.dagas19.glasses.core.speech.EngineEvent
import io.github.dagas19.glasses.core.talk.TalkSession
import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.PairRequest
import io.github.dagas19.glasses.core.wire.Person
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Pong
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Saving
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.core.wire.Weather
import io.github.dagas19.glasses.core.wire.Who
import io.github.dagas19.glasses.hub.call.Call

/**
 * Joins the lenses, their talk sessions, their calls to Nova and the cards.
 * [after] runs work once after some milliseconds, on any thread. [weather] = what a new lens should show; it never waits.
 * [newCall] and [newSession] make one call and one session for each lens.
 *
 * Sessions are never called while [lock] is held: they call back here from their own threads.
 */
class Hub(
    private val cards: Cards,
    private val after: (ms: Long, work: () -> Unit) -> Unit,
    private val log: (String) -> Unit,
    private val weather: () -> Weather?,
    private val newCall: (out: (ToGlasses) -> Unit, sound: (Int, ShortArray) -> Unit) -> Call,
    private val newSession: (out: (ToGlasses) -> Unit, heard: (EngineEvent.Words) -> Unit) -> TalkSession,
) : LensLinks {
    private val lock = Any()
    private val seats = mutableMapOf<String, Seat>()
    private var saving: Saving? = null

    override fun came(link: LensLink) = synchronized(lock) {
        val seat = seats.getOrPut(link.id) { Seat(link.id) }
        seat.link?.send(Bye("replaced"))
        seat.link = link
        seat.visits++
        link.send(Sync(seat.people, seat.lines.values.toList(), cards.valid()))
        weather()?.let(link::send)
        saving?.let(link::send)
        seat.call.cameBack()
    }

    fun hasLens(): Boolean = synchronized(lock) { seats.values.any { it.link != null } }

    override fun message(link: LensLink, m: ToHub) {
        val seat = synchronized(lock) { seatOf(link) } ?: return
        val session = seat.session
        when (m) {
            is Listen -> {
                synchronized(lock) { seat.listens(m) }
                session.listen(m)
            }
            is Place -> session.place(m)
            is Quiet -> session.quiet(m)
            is Got -> {
                val answer = m.id.takeIf { it.startsWith(ANSWER) }?.removePrefix(ANSWER)?.toIntOrNull()
                when {
                    answer == null -> cards.got(link, m)
                    m.how == "spoken" -> seat.call.ended(answer, stopped = false)
                    m.how == "stopped" -> seat.call.ended(answer, stopped = true)
                }
            }
            is Answer -> cards.answer(link, m)
            // The server reads these itself.
            is PairRequest, is Hello, is Pong, is State, is Log -> Unit
        }
    }

    override fun sound(link: LensLink, pcm: ShortArray, atMs: Long) {
        val seat = synchronized(lock) { seatOf(link) } ?: return
        seat.counts.sound(pcm)
        seat.session.sound(pcm, atMs)
    }

    /** The session waits a while: a short loss of the connection must not end the talk. */
    override fun gone(link: LensLink) {
        val seat: Seat
        val visits: Int
        synchronized(lock) {
            seat = seatOf(link) ?: return
            seat.link = null
            visits = seat.visits
        }
        after(KEEP_MS) {
            val stayedAway = synchronized(lock) {
                (seat.visits == visits).also { if (it) seats.remove(link.id) }
            }
            if (stayedAway) {
                seat.session.close()
                seat.call.close()
            }
        }
    }

    /** Returns how many connected lenses it was given to. */
    fun sendToAll(m: ToGlasses): Int = synchronized(lock) {
        val links = seats.values.mapNotNull { it.link }
        links.forEach { it.send(m) }
        links.size
    }

    /** Also for lenses that come later. Returns how many connected lenses it was given to. */
    fun saveBy(how: Saving): Int = synchronized(lock) {
        saving = how
        sendToAll(how)
    }

    /** Null for a link that is gone or was replaced by a newer one. */
    private fun seatOf(link: LensLink) = seats[link.id]?.takeIf { it.link === link }

    /** What belongs to one lens, also while it is away for a moment. */
    private inner class Seat(id: String) {
        var link: LensLink? = null
        var visits = 0
        var people = emptyList<Person>()
        val lines = LinkedHashMap<Int, Line>()
        val counts = HeardCounts(id, after, log)
        val call = newCall(::toLens) { number, pcm -> synchronized(lock) { link?.sound(number, pcm) } }
        val session = newSession(::fromSession) {
            counts.words(it)
            if (forNova) call.heard(it)
        }

        @Volatile
        private var forNova = false
        private var captions = false

        /** A new talk has new people, and the names of the old ones must not stand at its lines. */
        fun listens(l: Listen) {
            val nova = l.on && l.nova
            if (nova != forNova) call.newTalk()
            forNova = nova
            val wanted = l.on && l.captions
            if (wanted && !captions) {
                people = emptyList()
                lines.clear()
            }
            captions = wanted
        }

        private fun toLens(m: ToGlasses) = synchronized(lock) {
            link?.send(m)
            Unit
        }

        private fun fromSession(m: ToGlasses) = synchronized(lock) {
            if (m is Who) people = m.people
            if (m is Line) {
                lines[m.id] = m
                if (lines.size > KEEP_LINES) lines.remove(lines.keys.first())
            }
            link?.send(m)
            Unit
        }
    }

    companion object {
        const val KEEP_MS = 30_000L
        const val KEEP_LINES = 50

        /** What the id in a [Got] starts with when it is about an answer of Nova. */
        private const val ANSWER = "nova-"
    }
}
