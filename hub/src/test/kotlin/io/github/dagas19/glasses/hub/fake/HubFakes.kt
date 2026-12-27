package io.github.dagas19.glasses.hub.fake

import io.github.dagas19.glasses.core.talk.TalkSession
import io.github.dagas19.glasses.core.wire.Answer
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.hub.Cards
import io.github.dagas19.glasses.hub.Hub
import io.github.dagas19.glasses.hub.LensLink
import io.github.dagas19.glasses.hub.LensLinks
import io.github.dagas19.glasses.hub.call.Call
import io.github.dagas19.glasses.hub.call.FakeBrain
import io.github.dagas19.glasses.hub.call.NoVoice
import io.github.dagas19.glasses.hub.call.TestWorker

class FakeLink(override val id: String, override val local: Boolean = false) : LensLink {
    val sent = mutableListOf<ToGlasses>()
    val sounds = mutableListOf<Pair<Int, Int>>()

    override fun send(m: ToGlasses) {
        sent += m
    }

    override fun sound(number: Int, pcm: ShortArray) {
        sounds += number to pcm.size
    }
}

/** A hub for tests that are not about Nova. */
fun hubWithoutNova(
    cards: Cards,
    after: (Long, () -> Unit) -> Unit,
    newSession: (out: (ToGlasses) -> Unit) -> TalkSession,
) = Hub(
    cards,
    after,
    log = {},
    weather = { null },
    newCall = { out, sound -> Call(FakeBrain(), NoVoice, TestWorker(), { 0 }, 1, out, sound) },
) { out, _ -> newSession(out) }

/** Stands in for the hub when a server is tested. */
class FakeLinks : LensLinks {
    val connected = mutableListOf<LensLink>()
    val messages = mutableListOf<ToHub>()
    val soundTimes = mutableListOf<Long>()

    override fun came(link: LensLink) {
        connected += link
    }

    override fun message(link: LensLink, m: ToHub) {
        messages += m
    }

    override fun sound(link: LensLink, pcm: ShortArray, atMs: Long) {
        soundTimes += atMs
    }

    override fun gone(link: LensLink) {
        connected -= link
    }
}

class FakeCards : Cards {
    var cards = emptyList<Card>()
    val gots = mutableListOf<Got>()
    val answers = mutableListOf<Answer>()

    override fun valid() = cards

    override fun got(link: LensLink, g: Got) {
        gots += g
    }

    override fun answer(link: LensLink, a: Answer) {
        answers += a
    }
}

/** Time that passes only when a test says so. */
class FakeTimer : (Long, () -> Unit) -> Unit {
    private val waiting = mutableListOf<Pair<Long, () -> Unit>>()
    private var now = 0L

    override fun invoke(ms: Long, work: () -> Unit) {
        waiting += now + ms to work
    }

    fun pass(ms: Long) {
        now += ms
        val due = waiting.filter { it.first <= now }.sortedBy { it.first }
        waiting -= due.toSet()
        due.forEach { it.second() }
    }
}
