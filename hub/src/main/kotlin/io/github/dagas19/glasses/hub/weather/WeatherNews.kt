package io.github.dagas19.glasses.hub.weather

import io.github.dagas19.glasses.core.wire.Weather
import io.github.dagas19.glasses.net.engine.Worker

/** Keeps the temperature outside up to date while a lens is there. [read] may take long, so [worker] is only for this. */
class WeatherNews(
    private val worker: Worker,
    private val clock: () -> Long,
    private val read: () -> Int?,
    private val lensIsThere: () -> Boolean,
    private val out: (Weather) -> Unit,
) {
    private class Reading(val weather: Weather, val atMs: Long)

    @Volatile
    private var newest: Reading? = null
    private var running = false

    /** What a lens that just came should show. Never waits. */
    fun forNewLens(): Weather? {
        worker.run { if (!running) refresh() }
        return newest?.takeIf { clock() - it.atMs <= KEEP_MS }?.weather
    }

    private fun refresh() {
        running = lensIsThere()
        if (!running) return
        val temp = read()
        if (temp != null) {
            newest = Reading(Weather(temp), clock()).also { out(it.weather) }
        }
        worker.after(if (temp == null) AGAIN_MS else EVERY_MS, ::refresh)
    }

    companion object {
        const val EVERY_MS = 15 * 60_000L
        const val AGAIN_MS = 2 * 60_000L
        const val KEEP_MS = 2 * 60 * 60_000L
    }
}
