package io.github.dagas19.glasses.net.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ThreadWorkerTest {
    @Test
    fun `work runs in order, later work later, cancelled work never`() {
        val done = CopyOnWriteArrayList<String>()
        val end = CountDownLatch(1)
        ThreadWorker("test").use { worker ->
            // All of it is planned on the worker itself, so a slow computer cannot change the order.
            worker.run {
                worker.run { done += "second" }
                worker.after(60) {
                    done += "later"
                    end.countDown()
                }
                worker.after(30) { done += "cancelled" }.cancel()
                done += "first"
            }
            assertTrue(end.await(5, TimeUnit.SECONDS))
        }
        assertEquals(listOf("first", "second", "later"), done)
    }

    @Test
    fun `work after close is dropped without an error`() {
        val worker = ThreadWorker("test")
        worker.close()
        worker.run { error("ran") }
        worker.after(0) { error("ran") }.cancel()
    }
}
