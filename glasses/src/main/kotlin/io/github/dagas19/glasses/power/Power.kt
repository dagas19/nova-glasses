package io.github.dagas19.glasses.power

import java.util.EnumMap

enum class LockKind { WIFI, WAKE }

/** Who holds a lock, and for how long at most. */
enum class Hold(val kind: LockKind, val limitMs: Long) {
    /** Keeps the radio quick while somebody reads captions. Longer than the battery lasts with them. */
    CAPTIONS(LockKind.WIFI, 3 * 3_600_000L),

    /** Lights a dark display. After that the open screen keeps it on by itself. */
    LIGHT_UP(LockKind.WAKE, 3_000),
}

interface SystemLock {
    fun take()

    fun release()
}

/** Runs [after] some time. The answer calls it off. */
fun interface Later {
    fun after(ms: Long, work: () -> Unit): () -> Unit
}

/** The one place that takes locks. A lock whose owner forgets it goes when its time is over. */
class Power(
    private val later: Later,
    private val clock: () -> Long,
    private val lockFor: (Hold) -> SystemLock,
) {
    private class Held(val lock: SystemLock, val sinceMs: Long, val stopLimit: () -> Unit)

    private val held = EnumMap<Hold, Held>(Hold::class.java)
    private val doneMs = EnumMap<LockKind, Long>(LockKind::class.java)

    /** Taking it again starts its time again. */
    fun take(hold: Hold) {
        drop(hold)
        val lock = lockFor(hold)
        lock.take()
        held[hold] = Held(lock, clock(), later.after(hold.limitMs) { drop(hold) })
    }

    fun drop(hold: Hold) {
        val old = held.remove(hold) ?: return
        old.stopLimit()
        old.lock.release()
        doneMs[hold.kind] = (doneMs[hold.kind] ?: 0) + clock() - old.sinceMs
    }

    /** How long locks of this [kind] were held since the app started. */
    fun heldMs(kind: LockKind): Long =
        (doneMs[kind] ?: 0) + held.filterKeys { it.kind == kind }.values.sumOf { clock() - it.sinceMs }
}
