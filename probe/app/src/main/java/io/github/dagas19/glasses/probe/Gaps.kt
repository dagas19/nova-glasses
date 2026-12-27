package io.github.dagas19.glasses.probe

/** One time stamp: time since boot, clock time, and the process that wrote it. */
data class Beat(val sinceBoot: Long, val clock: Long, val pid: Int)

enum class GapKind { PAUSED, KILLED, REBOOT }

data class Gap(val from: Beat, val ms: Long, val kind: GapKind)

/** Finds holes longer than [limitMs], and every change of process or reboot, however short. */
fun findGaps(beats: List<Beat>, limitMs: Long = 2500): List<Gap> =
    beats.zipWithNext().mapNotNull { (a, b) ->
        when {
            // Time since boot went back, so only the clock can tell the length.
            b.sinceBoot < a.sinceBoot -> Gap(a, maxOf(0, b.clock - a.clock), GapKind.REBOOT)
            b.pid != a.pid -> Gap(a, b.sinceBoot - a.sinceBoot, GapKind.KILLED)
            b.sinceBoot - a.sinceBoot > limitMs -> Gap(a, b.sinceBoot - a.sinceBoot, GapKind.PAUSED)
            else -> null
        }
    }
