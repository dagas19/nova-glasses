package io.github.dagas19.glasses.probe

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Plays a tone. The best microphone listens too: does it get what the speaker plays? */
class SpeakerPage(host: Host) : Page(host, "speaker") {
    var asking = false
    var volume = ""

    override fun enter() {
        asking = false
        val audio = host.context.getSystemService(AudioManager::class.java)
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        host.report.add("volume", "now" to now, "max" to max)
        volume = "Volume: $now of $max"
        background { test() }
    }

    override fun draw(scene: Scene) {
        scene.title("Speaker")
        scene.block(230, volume)
        if (asking) {
            scene.block(280, "Did you hear it?", Scene.TITLE)
            scene.now(YES_NO)
        } else {
            scene.block(280, "A soft tone plays now.", Scene.TITLE)
            scene.now("Listen. Do not speak.")
        }
    }

    override fun onMove(move: Move) {
        if (!asking) return
        val heard = move.yesNo() ?: return
        host.report.add("speaker", "heard" to heard)
        host.finish(if (heard) "heard" else "not heard")
    }

    private fun test() {
        Thread.sleep(500)
        val microphone = openWinner()
        try {
            // The start of a recording can click or be empty, so it is heard and thrown away.
            microphone?.let { listen(it, SETTLE_MS) }
            val quiet = microphone?.let { listen(it, LISTEN_MS) }
            val withTone = play(microphone)
            if (quiet != null && withTone != null) {
                host.report.add(
                    "mic_with_tone", "layout" to microphone.layout, "silenced" to microphone.silenced,
                    *levelValues(quiet, "quiet_"), *levelValues(withTone, "tone_"),
                )
            }
        } finally {
            microphone?.close()
        }
        ui { asking = true }
    }

    /** Null if no way worked on the page before; the tone still plays then. */
    private fun openWinner(): Microphone? {
        val way = host.load(MicPage.KEY_WINNER)?.toIntOrNull()?.let(micWays::getOrNull)
        try {
            if (way != null) return Microphone.open(way)
            host.report.add("mic_with_tone", "failed" to "no working microphone")
        } catch (e: Exception) {
            host.report.add("mic_with_tone", "try" to way?.label, "failed" to e)
        }
        return null
    }

    /** Null if the microphone broke. */
    private fun listen(microphone: Microphone, ms: Long): Levels? {
        val levels = microphone.newLevels()
        val end = SystemClock.elapsedRealtime() + ms
        try {
            while (SystemClock.elapsedRealtime() < end) microphone.readInto(levels)
        } catch (e: IllegalStateException) {
            host.report.add("mic_with_tone", "failed" to e)
            return null
        }
        return levels
    }

    private fun play(microphone: Microphone?): Levels? {
        val tone = tone()
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(tone.size * 2)
            .build()
        try {
            check(track.write(tone, 0, tone.size) == tone.size) { "the tone was not taken" }
            val end = SystemClock.elapsedRealtime() + LISTEN_MS
            track.play()
            val levels = microphone?.let { listen(it, LISTEN_MS) }
            Thread.sleep(maxOf(0, end - SystemClock.elapsedRealtime()))
            host.report.add("tone", "played_frames" to track.playbackHeadPosition, "frames" to tone.size)
            return levels
        } finally {
            track.release()
        }
    }

    /** One second, a fifth of full loudness, soft at both ends. */
    private fun tone() = ShortArray(RATE) { i ->
        val edge = min(1.0, min(i, RATE - i) / (RATE * 0.05))
        (sin(2 * PI * 660 * i / RATE) * edge * 0.2 * Short.MAX_VALUE).toInt().toShort()
    }

    private companion object {
        const val RATE = 48000
        const val SETTLE_MS = 300L

        /** A bit longer than the tone, because the speaker starts late. */
        const val LISTEN_MS = 1400L
    }
}
