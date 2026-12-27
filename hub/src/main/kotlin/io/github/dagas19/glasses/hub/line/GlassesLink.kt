package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Ping
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.toJson
import io.github.dagas19.glasses.hub.LensLink
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import io.github.dagas19.glasses.core.wire.Frame as WireFrame

/** One pair of real glasses that is allowed in. */
internal class GlassesLink(
    override val id: String,
    private val session: WebSocketSession,
    private val time: LineTime,
) : LensLink {
    override val local = false

    /** Is complete when a Bye is on its way. */
    val leaving = CompletableDeferred<Unit>()

    private val outbox = Outbox()
    private val news = Channel<Unit>(Channel.CONFLATED)
    private val moreSound = Channel<Unit>(Channel.CONFLATED)
    private val dueSound = Channel<WireFrame>(Channel.UNLIMITED)
    private val pace = MutableStateFlow(Pace.LIT)
    private var display = true
    private var listening = false

    @Volatile
    private var heard = true

    override fun send(m: ToGlasses) {
        outbox.add(m)
        news.trySend(Unit)
        if (m is Bye) leaving.complete(Unit)
    }

    override fun sound(number: Int, pcm: ShortArray) {
        outbox.add(WireFrame.sound(number, 0, pcm))
        moreSound.trySend(Unit)
    }

    fun heard() {
        heard = true
    }

    /** This and [listens] are called by the one who reads. */
    fun display(on: Boolean) {
        display = on
        changePace()
    }

    fun listens(on: Boolean) {
        listening = on
        changePace()
    }

    private fun changePace() {
        pace.value = if (listening) Pace.TALK else if (display) Pace.LIT else Pace.REST
    }

    /** Takes the next message only when the one before has left, so what is old by then is never sent. */
    suspend fun write() {
        for (new in news) {
            while (true) {
                val m = outbox.next()
                val sound = if (m == null) dueSound.tryReceive().getOrNull() ?: break else null
                when {
                    m != null -> session.send(Frame.Text(m.toJson()))
                    sound != null && outbox.wants(sound) -> session.send(Frame.Binary(true, sound.toBytes()))
                }
                session.flush()
                if (m is Bye) return session.close()
            }
        }
    }

    /** Lets sound go only [AHEAD_MS] before it is played: what is on its way stands before every later text. */
    suspend fun speak() {
        var playedAt = 0L
        for (more in moreSound) {
            while (true) {
                val sound = outbox.nextSound() ?: break
                val now = time.now()
                playedAt = maxOf(playedAt, now) + sound.data.size / BYTES_PER_MS
                val early = playedAt - now - AHEAD_MS
                if (early > 0) time.wait(early)
                dueSound.trySend(sound)
                news.trySend(Unit)
            }
        }
    }

    /** Returns when the glasses did not answer. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun ping() {
        var number = 0
        pace.transformLatest { pace ->
            var silent = 0
            while (silent < pace.mostSilent) {
                heard = false
                send(Ping(++number))
                time.wait(pace.ms)
                silent = if (heard) 0 else silent + 1
            }
            emit(Unit)
        }.first()
    }

    /** One ping each [ms]. After [mostSilent] of them without an answer the glasses are gone. */
    private enum class Pace(val ms: Long, val mostSilent: Int) {
        /** In a talk a dead line costs words, so both sides have to see it soon. */
        TALK(5_000, 2),
        LIT(15_000, 1),
        REST(60_000, 1),
    }

    companion object {
        const val AHEAD_MS = 2_000L
        private const val BYTES_PER_MS = 32
    }
}
