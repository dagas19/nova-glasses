package io.github.dagas19.glasses.net.engine

import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Does all work one after the other, now or later. What only runs here needs no locks. */
interface Worker {
    /** Never waits. Work that is given from inside other work comes after it. */
    fun run(work: () -> Unit)

    fun after(ms: Long, work: () -> Unit): Waiting
}

fun interface Waiting {
    fun cancel()
}

/** A [Worker] with a thread of its own. After [close] all work is dropped. */
class ThreadWorker(name: String) : Worker, AutoCloseable {
    private val executor = ScheduledThreadPoolExecutor(
        1,
        { work -> Thread(work, name).apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { removeOnCancelPolicy = true }

    override fun run(work: () -> Unit) = executor.execute { loud(work) }

    override fun after(ms: Long, work: () -> Unit): Waiting {
        val waiting = executor.schedule({ loud(work) }, ms, TimeUnit.MILLISECONDS)
        return Waiting { waiting.cancel(false) }
    }

    override fun close() {
        executor.shutdownNow()
    }

    /** The executor keeps errors to itself, so a mistake in the code would go unseen. */
    private fun loud(work: () -> Unit) {
        try {
            work()
        } catch (e: Throwable) {
            Thread.currentThread().let { it.uncaughtExceptionHandler.uncaughtException(it, e) }
        }
    }
}
