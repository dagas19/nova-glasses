package io.github.dagas19.glasses.probe

import android.content.Intent
import android.os.Process
import java.util.Locale

/** What happens to the app when the glasses come off and when they are folded. */
class WearPage(host: Host) : Page(host, "wear") {
    /** Saved, so the page can go on after a kill. */
    private data class Start(val clock: Long, val pid: Int, val opened: Int)

    var waitSeconds = 0L
    var pickedUp = false
    var results: List<String>? = null
    private var summary = ""
    private var start = Start(0, 0, 0)

    // The screen must be free to go dark here, that is part of the test.
    override val keepsScreenOn get() = false

    // Hands touch the pad when the glasses come off.
    override val doubleTapSkips get() = false

    override fun enter() {
        results = null
        val saved = host.load(KEY_START)?.split(" ")
        pickedUp = saved != null
        if (saved == null) {
            start = Start(System.currentTimeMillis(), Process.myPid(), MainActivity.openedCount)
            host.save(KEY_START, "${start.clock} ${start.pid} ${start.opened}")
        } else {
            start = Start(saved[0].toLong(), saved[1].toInt(), saved[2].toInt())
            host.report.add("wear_picked_up", "new_process" to (start.pid != Process.myPid()))
        }
        tick()
        host.context.startForegroundService(Intent(host.context, BeatService::class.java))
    }

    override fun draw(scene: Scene) {
        scene.title("Take off and fold")
        val shown = results
        if (shown != null) {
            scene.rows(224, shown)
            scene.now("Tap = done. Swipe = not finished, measure on.")
            return
        }
        scene.rows(
            222,
            listOf(
                "1. Take them off for 1 minute.",
                "2. Put them on again.",
                "3. Fold them for 1 minute.",
                "4. Open them and put them on.",
                "App closed? Open Glasses Test again.",
            ),
            29,
        )
        if (pickedUp) scene.text(372, "Welcome back. The app was closed.")
        scene.rows(400, listOf("Last: ${BeatService.lastChange}"))
        scene.now(if (waitSeconds > 0) "Do steps 1 to 4 now. ($waitSeconds s left)" else "All 4 steps done? Then tap.")
    }

    override fun tick() {
        val passed = (System.currentTimeMillis() - start.clock) / 1000
        // Below zero means the clock was set back; then nobody should have to wait.
        waitSeconds = if (passed < 0) 0 else maxOf(0, BOTH_STEPS_SECONDS - passed)
        host.redraw()
    }

    override fun onMove(move: Move) {
        when {
            results == null -> if (move == Move.TAP && waitSeconds == 0L) showResults()
            move == Move.TAP -> host.finish(summary)
            move == Move.FORWARD || move == Move.BACK -> {
                results = null
                host.redraw()
            }
        }
    }

    private fun showResults() {
        BeatService.writeBeat(host.report)
        val gaps = findGaps(BeatService.readBeats(host.report, start.clock))
        val stopped = start.pid != Process.myPid()
        val kept = !stopped && start.opened == MainActivity.openedCount
        host.report.add(
            "wear_result", "gaps" to gaps.map { "${it.kind} ${it.ms} ms at ${it.from.clock}" },
            "app_stopped" to stopped, "screen_kept" to kept,
        )
        summary = "kept ${word(kept)}, stopped ${word(stopped)}, holes ${gaps.size}"
        results = listOf(
            "Screen still ours: ${word(kept)}",
            "App was stopped: ${word(stopped)}",
            "Holes in the time stamps: ${gaps.size}",
        ) + gaps.sortedByDescending { it.ms }.take(4)
            .map { "  ${it.ms / 1000} s, ${it.kind.name.lowercase(Locale.US)}" }
        host.redraw()
    }

    private fun word(yes: Boolean) = if (yes) "yes" else "no"

    companion object {
        const val KEY_START = "wear_start"
        private const val BOTH_STEPS_SECONDS = 110L
    }
}
