package io.github.dagas19.glasses.net.engine

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** All work runs on the thread of the test, and time only goes on when the test says so. It is its own clock. */
class HandWorker : Worker, () -> Long {
    private class Later(val atMs: Long, val work: () -> Unit)

    private val arrived = LinkedBlockingQueue<() -> Unit>()
    private val later = mutableListOf<Later>()
    private var now = 1_000_000L

    override fun invoke() = now

    override fun run(work: () -> Unit) = arrived.put(work)

    override fun after(ms: Long, work: () -> Unit): Waiting {
        val waiting = Later(now + maxOf(ms, 0), work)
        later += waiting
        return Waiting { later -= waiting }
    }

    /** Does what is due by now. */
    fun settle() = forward(0)

    fun forward(ms: Long) {
        val end = now + ms
        while (true) {
            val work = arrived.poll()
            if (work != null) {
                work()
                continue
            }
            val next = later.filter { it.atMs <= end }.minByOrNull { it.atMs } ?: break
            later -= next
            now = next.atMs
            next.work()
        }
        now = end
    }

    /** For what comes over a real socket: waits for it, but the time of the test stands still. */
    fun until(what: String, done: () -> Boolean) {
        val giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            check(System.nanoTime() < giveUp) { "did not come: $what" }
            arrived.poll(20, TimeUnit.MILLISECONDS)?.invoke()
        }
    }
}
