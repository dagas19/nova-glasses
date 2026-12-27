package io.github.dagas19.glasses.probe

import kotlin.math.roundToInt

/** Tries each way to record and keeps only numbers, never sound. */
class MicPage(host: Host) : Page(host, "microphone") {
    enum class State { START, REFUSED, WAIT, SPEAK, DONE }

    var state = State.START
    var current = 0
    var rows = listOf<String>()
    private var winner: Int? = null
    private val count = micWays.size

    override fun draw(scene: Scene) {
        scene.title("Microphone")
        when (state) {
            State.START -> {
                scene.block(230, "You will read one sentence $count times. No sound is kept, only numbers.")
                scene.now("Tap to start. If the glasses ask, allow the microphone.")
            }
            State.REFUSED -> {
                scene.block(230, "The microphone was not allowed, so it could not be tested.")
                scene.block(310, "Still no question? Remove the app and install it again.")
                scene.now("Tap to go on. Swipe = ask again.")
            }
            State.WAIT -> {
                scene.block(230, "Wait ...", Scene.TITLE)
                scene.now("Get ready: ${current + 1} of $count")
            }
            State.SPEAK -> {
                scene.block(230, "SPEAK NOW", 32)
                scene.block(280, "Read this out loud:")
                scene.block(320, SENTENCE, Scene.TITLE)
                scene.now("Speak: ${current + 1} of $count")
            }
            State.DONE -> {
                scene.rows(230, rows, 30)
                scene.now("Tap to go on.")
            }
        }
    }

    override fun enter() {
        state = State.START
        winner = null
        host.save(KEY_WINNER, null)
    }

    override fun onMove(move: Move) {
        when (state) {
            State.START -> if (move == Move.TAP) host.askForMicrophone()
            State.REFUSED -> if (move == Move.TAP) host.finish("not allowed") else host.askForMicrophone()
            State.DONE -> if (move == Move.TAP) {
                host.finish(winner?.let { "${micWays[it].label} works" } ?: "no real sound")
            }
            else -> Unit
        }
    }

    override fun onMicrophoneAnswer(allowed: Boolean) {
        host.report.add("microphone_allowed", "yes" to allowed)
        state = if (allowed) State.WAIT else State.REFUSED
        host.redraw()
        if (allowed) background { runAll() }
    }

    private fun runAll() {
        val results = mutableListOf<String>()
        while (results.size < count && open) {
            val index = results.size
            ui {
                current = index
                state = State.WAIT
            }
            Thread.sleep(1200)
            if (!host.onScreen) continue
            results += runOne(index) ?: continue
        }
        ui {
            rows = results
            state = State.DONE
            winner?.let { host.save(KEY_WINNER, it.toString()) }
            host.report.add("mic_winner", "try" to winner?.let { micWays[it].label })
        }
    }

    /** One row for the page, or null if the app left the lens and the try must be repeated. */
    private fun runOne(index: Int): String? {
        val label = micWays[index].label
        val microphone = try {
            Microphone.open(micWays[index])
        } catch (e: Exception) {
            host.report.add("mic", "try" to label, "opened" to false, "refused" to e.message)
            return "$label: ${e.message}"
        }
        return try {
            microphone.use { listen(it, index) }
        } catch (e: Exception) {
            host.report.add("mic", "try" to label, "opened" to true, "failed" to e)
            "$label: ${e.message}"
        }
    }

    private fun listen(microphone: Microphone, index: Int): String? {
        val label = micWays[index].label
        val levels = microphone.newLevels()
        var firstDataMs: Long? = null
        var firstSoundMs: Long? = null
        var silenced: Boolean? = null
        ui { state = State.SPEAK }
        while (microphone.msSinceStart() < TRY_MS) {
            if (!open || !host.onScreen) {
                host.report.add("mic_cut_off", "try" to label)
                return null
            }
            if (!microphone.readInto(levels)) continue
            if (firstDataMs == null) firstDataMs = microphone.msSinceStart()
            if (firstSoundMs == null && levels.hasSound) firstSoundMs = microphone.msSinceStart()
            // True once is enough to spoil a try, so it stays true.
            if (silenced != true) silenced = microphone.silenced ?: silenced
        }
        host.report.add(
            "mic", "try" to label, "opened" to true, "layout" to microphone.layout, "rate" to micWays[index].rate,
            "silenced" to silenced, *levelValues(levels), "first_data_ms" to firstDataMs,
            "first_sound_ms" to firstSoundMs, "first_sound_in_audio_ms" to levels.firstNonZeroMs(),
            "real_sound" to levels.hasRealSound, "min_peak" to Levels.MIN_PEAK,
            "max_zero_share" to Levels.MAX_ZERO_SHARE, "any_non_zero_sample" to levels.hasSound,
            "refused" to microphone.refused,
        )
        if (levels.hasRealSound && winner == null) winner = index
        val all = 0 until levels.channels
        return "$label: " + when {
            levels.frames == 0L -> "opened, no data"
            !levels.hasSound && silenced == true -> "silenced by system"
            !levels.hasSound -> "only zeros"
            else -> "peak ${percent(all.maxOf(levels::peak))}, zeros ${percent(all.minOf(levels::zeroShare))}"
        }
    }

    private fun percent(share: Double) = "${(share * 100).roundToInt()}%"

    companion object {
        /** Place in [micWays] of the way that works, for the speaker page. */
        const val KEY_WINNER = "mic_winner"
        private const val TRY_MS = 4000L
        private const val SENTENCE = "The train leaves at ten past nine, so we should be there early."
    }
}
