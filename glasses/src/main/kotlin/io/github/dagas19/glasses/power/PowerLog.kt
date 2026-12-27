package io.github.dagas19.glasses.power

import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.wire.Saving
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Counters of the system. [chargeUah] = charge left, [currentUa] = what flows now, minus = out. Null = not told. */
data class Counters(val chargeUah: Int?, val currentUa: Int?, val sentBytes: Long, val receivedBytes: Long)

/** One row for each state the glasses were in: what it cost. Numbers only. */
class PowerLog(
    private val power: Power,
    private val later: Later,
    private val clock: () -> Long,
    private val counters: () -> Counters,
    private val out: (JsonObject) -> Unit,
) {
    private data class Kind(val display: Boolean, val listening: Boolean, val charging: Boolean, val saving: Saving)

    private class Begin(
        val kind: Kind,
        val atMs: Long,
        val battery: LensEvent.Battery,
        val counters: Counters,
        val wifiMs: Long,
        val wakeMs: Long,
    )

    private var begin: Begin? = null
    private val currents = mutableListOf<Int>()
    private var stopReading: () -> Unit = {}

    fun now(display: Boolean, listening: Boolean, battery: LensEvent.Battery, saving: Saving) {
        val kind = Kind(display, listening, battery.charging, saving)
        val old = begin
        if (old?.kind == kind) return
        val new = Begin(
            kind, clock(), battery, counters(), power.heldMs(LockKind.WIFI), power.heldMs(LockKind.WAKE),
        )
        begin = new
        if (old != null) out(row(old, new))
        currents.clear()
        stopReading()
        if (listening) readLater()
    }

    /** The current jumps, so only many readings together say something. Never at rest: it would wake the glasses. */
    private fun readLater() {
        stopReading = later.after(READ_EVERY_MS) {
            counters().currentUa?.let(currents::add)
            readLater()
        }
    }

    private fun row(from: Begin, to: Begin) = buildJsonObject {
        val ms = to.atMs - from.atMs
        put("ms", ms)
        put("charging", from.kind.charging)
        put("mic_ms", if (from.kind.listening) ms else 0)
        put("display_ms", if (from.kind.display) ms else 0)
        put("awake", from.kind.saving.awake)
        put("together", from.kind.saving.together)
        put("way", from.kind.saving.mic)
        if (currents.isNotEmpty()) {
            put("ma", currents.average() / 1_000)
            put("readings", currents.size)
        }
        put("wifi_lock_ms", to.wifiMs - from.wifiMs)
        put("wake_lock_ms", to.wakeMs - from.wakeMs)
        put("uah_from", from.counters.chargeUah)
        put("uah_to", to.counters.chargeUah)
        put("percent_from", from.battery.percent)
        put("percent_to", to.battery.percent)
        put("temp_from", from.battery.temp)
        put("temp_to", to.battery.temp)
        put("sent", to.counters.sentBytes - from.counters.sentBytes)
        put("received", to.counters.receivedBytes - from.counters.receivedBytes)
    }

    private companion object {
        const val READ_EVERY_MS = 5_000L
    }
}
