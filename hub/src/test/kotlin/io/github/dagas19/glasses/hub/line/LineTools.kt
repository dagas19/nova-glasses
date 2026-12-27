package io.github.dagas19.glasses.hub.line

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.hub.LensLink
import io.github.dagas19.glasses.hub.LensLinks
import io.github.dagas19.glasses.hub.pairing.CERTIFICATE
import io.github.dagas19.glasses.hub.pairing.Pairing
import io.github.dagas19.glasses.net.line.PairedHub
import io.github.dagas19.glasses.net.line.PinnedHubLine
import io.github.dagas19.glasses.net.line.fingerprint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Waits until something is true, because the other side runs on its own threads. */
fun eventually(what: String, seconds: Int = 5, isTrue: () -> Boolean) {
    val end = System.nanoTime() + seconds * 1_000_000_000L
    while (!isTrue()) {
        check(System.nanoTime() < end) { "not in $seconds s: $what" }
        Thread.sleep(5)
    }
}

/** Stands in for the hub and remembers in which order things came, over all links. */
class Recorder : LensLinks {
    val links: MutableList<LensLink> = Collections.synchronizedList(mutableListOf())
    val messages: MutableList<ToHub> = Collections.synchronizedList(mutableListOf())
    val sounds: MutableList<Pair<Long, ShortArray>> = Collections.synchronizedList(mutableListOf())
    val gone: MutableList<LensLink> = Collections.synchronizedList(mutableListOf())

    override fun came(link: LensLink) {
        links += link
    }

    override fun message(link: LensLink, m: ToHub) {
        messages += m
    }

    override fun sound(link: LensLink, pcm: ShortArray, atMs: Long) {
        sounds += atMs to pcm
    }

    override fun gone(link: LensLink) {
        gone += link
    }
}

/** Time that a test turns by hand. */
class HandTime {
    private val waiting = mutableListOf<Pair<Long, CompletableDeferred<Unit>>>()
    private var now = 0L
    val line = LineTime({ synchronized(this) { now } }, ::wait)

    private suspend fun wait(ms: Long) {
        val over = CompletableDeferred<Unit>()
        synchronized(this) { waiting += now + ms to over }
        try {
            over.await()
        } finally {
            synchronized(this) { waiting.removeAll { it.second === over } }
        }
    }

    /** How long each open wait still lasts. */
    fun left(): List<Long> = synchronized(this) { waiting.map { it.first - now } }

    fun pass(ms: Long) = synchronized(this) {
        now += ms
        waiting.filter { it.first <= now }.map { it.second }
    }.forEach { it.complete(Unit) }
}

/** The real glasses' side of the line, with everything it told. */
class Glasses(pairing: Pairing, port: Int, key: String, addresses: List<String> = listOf("127.0.0.1")) : AutoCloseable {
    val events = LinkedBlockingQueue<HubEvent>()
    private val fingerprint = fingerprint(pairing.certificate.getCertificate(CERTIFICATE).publicKey)
    val line = PinnedHubLine(PairedHub(addresses, port, fingerprint), hello(key), { 1_000 }, out = events::add)

    inline fun <reified T : ToGlasses> next(): T {
        while (true) {
            val event = checkNotNull(events.poll(5, TimeUnit.SECONDS)) { "no ${T::class.simpleName} came" }
            val message = (event as? HubEvent.Message)?.message
            if (message is T) return message
        }
    }

    override fun close() = line.close()
}

fun hello(key: String) = Hello(listOf(1, 1), "g1", key, "0.1.0", listOf("pcm16"), listOf(480, 640))

fun portOf(server: io.ktor.server.engine.EmbeddedServer<*, *>): Int =
    runBlocking { server.engine.resolvedConnectors().single().port }
