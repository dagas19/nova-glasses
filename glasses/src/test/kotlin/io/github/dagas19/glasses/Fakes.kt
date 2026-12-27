package io.github.dagas19.glasses

import io.github.dagas19.glasses.core.fake.FixedClock
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Saving
import io.github.dagas19.glasses.mic.EarOut
import io.github.dagas19.glasses.mic.MicWay
import io.github.dagas19.glasses.mic.PIECE_MS
import io.github.dagas19.glasses.mic.Recorder
import io.github.dagas19.glasses.mic.Recorders
import io.github.dagas19.glasses.power.Later
import io.github.dagas19.glasses.speaker.Speaker
import kotlinx.serialization.json.JsonObject

/** Runs work when a test moves the clock. */
class FakeLater(private val clock: FixedClock) : Later {
    private class Job(val atMs: Long, val work: () -> Unit)

    private val jobs = mutableListOf<Job>()

    /** How long each timer that is running now still has. */
    val waiting get() = jobs.map { it.atMs - clock.now }

    override fun after(ms: Long, work: () -> Unit): () -> Unit {
        val job = Job(clock.now + ms, work)
        jobs += job
        return { jobs -= job }
    }

    fun pass(ms: Long) {
        val end = clock.now + ms
        while (true) {
            val next = jobs.filter { it.atMs <= end }.minByOrNull { it.atMs } ?: break
            jobs -= next
            clock.now = next.atMs
            next.work()
        }
        clock.now = end
    }
}

/** Remembers what it was asked. The test sends the events that would come back. */
class FakeBody : Body {
    val drawn = mutableListOf<Scene>()
    val calls = mutableListOf<String>()
    var microphoneWanted = false
        private set
    var headOn = false
        private set

    override fun draw(scene: Scene) {
        drawn += scene
    }

    override fun lightUp() {
        calls += "light up"
    }

    override fun brightness(level: Float) {
        calls += "brightness $level"
    }

    override fun microphone(open: Boolean) {
        microphoneWanted = open
    }

    override fun closeWhenQuiet(on: Boolean) {
        calls += "close when quiet $on"
    }

    override fun headSensor(on: Boolean) {
        headOn = on
    }

    override fun saving(how: Saving) {
        calls += "$how"
    }

    override fun save(name: String, value: String) {
        calls += "save $name=$value"
    }

    override fun wifiOn() {
        calls += "wifi"
    }
}

/** Remembers the pieces of each number. The test says when they were played. */
class FakeSpeaker : Speaker {
    val pieces = mutableListOf<Pair<Int, Int>>()
    var stops = 0
        private set

    override fun play(number: Int, pcm: ShortArray) {
        pieces += number to pcm.size
    }

    override fun stop() {
        stops++
    }
}

/** One piece from the fake microphone:every sample of a channel has the value of that channel. */
fun flat(way: MicWay, values: (channel: Int) -> Int) =
    ShortArray(way.pieceSize) { values(it % way.channels).toShort() }

/** Each piece takes 40 ms on the [clock]. [sound] = the piece at this time, null = nothing comes. */
class FakeRecorders(
    private val clock: FixedClock,
    private val sound: (way: MicWay, atMs: Long) -> ShortArray?,
) : Recorders {
    val tried = mutableListOf<String>()
    val refuse = mutableSetOf<String>()
    var silenced = false
    var openNow = 0
        private set
    var openMost = 0
        private set

    override fun open(way: MicWay): Recorder {
        tried += way.name
        check(way.name !in refuse) { "not opened" }
        openNow++
        openMost = maxOf(openMost, openNow)
        return object : Recorder {
            override val piece = ShortArray(way.pieceSize)

            override fun next(): Long? {
                val atMs = clock.now
                clock.now += PIECE_MS
                val new = sound(way, atMs) ?: return null
                new.copyInto(piece)
                return atMs
            }

            override fun silenced() = silenced

            override fun close() {
                openNow--
            }
        }
    }
}

class FakeEarOut : EarOut {
    val sounds = mutableListOf<Pair<Long, ShortArray>>()
    val raws = mutableListOf<Array<ShortArray>>()
    val quiets = mutableListOf<Quiet>()
    val states = mutableListOf<Pair<Boolean, String?>>()
    val logs = mutableListOf<JsonObject>()
    val sending = mutableListOf<Boolean>()

    override fun sending(on: Boolean) {
        sending += on
    }

    override fun sound(pcm: ShortArray, atMs: Long) {
        sounds += atMs to pcm
    }

    override fun raw(raw: Array<ShortArray>, atMs: Long) {
        raws += raw
    }

    override fun quiet(q: Quiet) {
        quiets += q
    }

    override fun microphone(open: Boolean, trouble: String?) {
        states += open to trouble
    }

    override fun log(data: JsonObject) {
        logs += data
    }
}
