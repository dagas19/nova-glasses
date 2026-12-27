package io.github.dagas19.glasses.mic

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.abs

/** How loud each channel was, and how many pieces left the glasses: a row for every 30 s in which sound left. */
class Levels(channels: Int, private var sinceMs: Long) {
    private val highest = IntArray(channels)
    private var sentBefore = 0L

    /** Null = no row now.[sent] = pieces that left since the microphone opened. */
    fun piece(samples: ShortArray, sent: Long, nowMs: Long): JsonObject? {
        for (i in samples.indices) {
            val channel = i % highest.size
            highest[channel] = maxOf(highest[channel], abs(samples[i].toInt()))
        }
        if (nowMs - sinceMs < EVERY_MS) return null
        val row = if (sent == sentBefore) null else buildJsonObject {
            putJsonArray("levels") { highest.forEach { add(it) } }
            put("sent", sent - sentBefore)
        }
        sinceMs = nowMs
        sentBefore = sent
        highest.fill(0)
        return row
    }

    private companion object {
        const val EVERY_MS = 30_000
    }
}
