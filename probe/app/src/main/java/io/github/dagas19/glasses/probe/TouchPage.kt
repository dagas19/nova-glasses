package io.github.dagas19.glasses.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock

/** Asks for each move and logs what the system really sends. */
class TouchPage(host: Host) : Page(host, "touch") {
    /** [move] null: ask if a photo was taken. [swallow]: keep the side button away from the system. */
    private class Step(val move: Move?, val swallow: Boolean = false)

    private val steps = Move.entries.map { Step(it) } + Step(null) +
        Step(Move.SIDE_SHORT, swallow = true) + Step(Move.SIDE_LONG, swallow = true) + Step(null, swallow = true)

    var index = 0
    var counted = 0
    var seen = listOf<String>()
    private var lastEvent = 0L
    private var receiver: BroadcastReceiver? = null
    private val broadcastJoiner = MoveJoiner()
    private val results = mutableListOf<String>()

    val stepCount get() = steps.size
    override val doubleTapSkips get() = false

    override fun enter() {
        if (begin()) listenToBroadcasts()
    }

    /** False if there is no step left, because the last one was the one cut off. */
    fun begin(): Boolean {
        val saved = host.load(KEY_STEP)?.split(" ")
        index = 0
        results.clear()
        if (saved != null) {
            // That step may be what closed the app, so it is not asked a second time.
            val cutOff = saved[0].toInt()
            host.report.add("touch_step_interrupted", "step" to cutOff + 1,
                "move" to (steps[cutOff].move?.name ?: "PHOTO_QUESTION"), "swallow" to steps[cutOff].swallow)
            results += saved.drop(1)
            index = cutOff
            nextStep()
        } else {
            startStep()
        }
        return host.load(KEY_STEP) != null
    }

    private fun listenToBroadcasts() {
        val filter = IntentFilter().apply {
            BUTTON_ACTIONS.forEach { addAction(BUTTON_PREFIX + it) }
            for (prefix in OTHER_PREFIXES) OTHER_ACTIONS.forEach { addAction(prefix + it) }
            // Above anything the system may have registered, so we hear the button first.
            priority = Int.MAX_VALUE
        }
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // Not on the photo question: there the button must be able to stop a video.
                val swallowed = isOrderedBroadcast && host.onScreen &&
                    steps[index].swallow && steps[index].move != null &&
                    intent.action.orEmpty().startsWith(BUTTON_PREFIX + "ACTION_SPRITE_BUTTON")
                if (swallowed) abortBroadcast()
                onBroadcast(intent, isOrderedBroadcast, swallowed)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            host.context.registerReceiver(listener, filter, Context.RECEIVER_EXPORTED)
        } else {
            host.context.registerReceiver(listener, filter)
        }
        receiver = listener
    }

    override fun leave() {
        receiver?.let(host.context::unregisterReceiver)
        receiver = null
    }

    override fun draw(scene: Scene) {
        val step = steps[index]
        scene.title("Touch and buttons  ${index + 1}/${steps.size}")
        if (step.move == null) {
            scene.block(230, "Did the glasses take a photo or a video just now?", Scene.TITLE)
            scene.block(330, "Still recording a video? Press the side button once first.")
            scene.now(YES_NO)
            return
        }
        scene.text(226, step.move.label, Scene.TITLE)
        scene.text(256, "Do it slowly, 3 times:  $counted of 3")
        if (step.swallow) scene.text(283, "This time we keep the button.")
        scene.rows(318, seen, 26)
        scene.now("Nothing happens? Wait 10 seconds, it goes on by itself.")
    }

    override fun onShown() {
        lastEvent = SystemClock.elapsedRealtime()
    }

    override fun onRawKey(text: String) = show(text)

    override fun onMove(move: Move) {
        val step = steps[index]
        if (step.move != null) {
            count(move)
            return
        }
        val yes = move.yesNo() ?: return
        photoAnswer(step, yes)
    }

    override fun tick() {
        if (SystemClock.elapsedRealtime() - lastEvent < QUIET_MS) return
        val step = steps[index]
        if (step.move == null) photoAnswer(step, null) else endStep(step.move, timedOut = true)
    }

    private fun onBroadcast(intent: Intent, ordered: Boolean, swallowed: Boolean) {
        val action = intent.action.orEmpty()
        // Only the names of the extras: a value could hold something private.
        host.report.add(
            "broadcast", "action" to action, "ordered" to ordered, "swallowed" to swallowed,
            "on_screen" to host.onScreen, "extras" to intent.extras?.keySet()?.toList(),
            "ms_since_last" to SystemClock.elapsedRealtime() - lastEvent,
        )
        show(action.substringAfter("ACTION_").removePrefix("SPRITE_"))
        val move = when (action.substringAfter("ACTION_")) {
            "SPRITE_BUTTON_CLICK" -> Move.SIDE_SHORT
            "SPRITE_BUTTON_LONG_PRESS" -> Move.SIDE_LONG
            "AI_START" -> Move.LONG_PRESS
            else -> return
        }
        broadcastJoiner.join(move, SystemClock.uptimeMillis())?.let(::count)
    }

    private fun show(text: String) {
        val now = SystemClock.elapsedRealtime()
        seen = (seen + "+${now - lastEvent} ms  $text").takeLast(4)
        lastEvent = now
        host.redraw()
    }

    private fun count(move: Move) {
        val wanted = steps[index].move
        if (move != wanted) return
        counted++
        if (counted == 3) endStep(wanted, timedOut = false)
    }

    private fun endStep(move: Move, timedOut: Boolean) {
        host.report.add(
            "touch_result", "move" to move.name, "swallow" to steps[index].swallow,
            "counted" to counted, "timed_out" to timedOut,
        )
        if (counted > 0) results += move.name
        nextStep()
    }

    private fun photoAnswer(step: Step, yes: Boolean?) {
        host.report.add("photo_taken", "swallow" to step.swallow, "yes" to yes)
        nextStep()
    }

    private fun nextStep() {
        if (index == steps.lastIndex) {
            host.save(KEY_STEP, null)
            host.finish("${results.distinct().size} of ${Move.entries.size} moves seen")
            return
        }
        index++
        startStep()
    }

    private fun startStep() {
        counted = 0
        seen = emptyList()
        lastEvent = SystemClock.elapsedRealtime()
        host.save(KEY_STEP, (listOf(index) + results).joinToString(" "))
        host.report.add("touch_step", "move" to steps[index].move?.name, "swallow" to steps[index].swallow)
        host.redraw()
    }

    companion object {
        /** The running step and the moves seen so far: survives a kill. */
        const val KEY_STEP = "touch_step"
        private const val QUIET_MS = 10_000
        private const val BUTTON_PREFIX = "com.android.action."
        private val BUTTON_ACTIONS = listOf("DOWN", "UP", "CLICK", "DOUBLE_CLICK", "LONG_PRESS", "VERY_VERY_LONG_PRESS")
            .map { "ACTION_SPRITE_BUTTON_$it" }

        /** Nobody wrote down which prefix these have, so both are listened to. */
        private val OTHER_PREFIXES = listOf(BUTTON_PREFIX, "com.rokid.sprite.")
        private val OTHER_ACTIONS = listOf(
            "ACTION_AI_START", "ACTION_TWO_FINGER_SINGLE_TAP", "ACTION_TWO_FINGER_DOUBLE_TAP",
            "ACTION_TWO_FINGER_SWIPE_FORWARD", "ACTION_TWO_FINGER_SWIPE_BACK",
        )
    }
}
