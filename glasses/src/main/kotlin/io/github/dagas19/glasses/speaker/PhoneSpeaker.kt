package io.github.dagas19.glasses.speaker

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The real speaker. [played] comes on its own thread when all of a number was heard, not when it was stopped. */
class PhoneSpeaker(private val played: (number: Int) -> Unit) : Speaker {
    private class Speech(val number: Int) {
        val pieces = LinkedBlockingQueue<ShortArray>()

        @Volatile
        var wanted = true
    }

    private val thread = Executors.newSingleThreadExecutor { Thread(it, "speaker") }
    private var speech: Speech? = null

    override fun play(number: Int, pcm: ShortArray) {
        val now = speech?.takeIf { it.number == number } ?: begin(number)
        now.pieces += pcm
    }

    override fun stop() {
        val old = speech ?: return
        speech = null
        old.wanted = false
        old.pieces += END
    }

    private fun begin(number: Int): Speech {
        stop()
        return Speech(number).also {
            speech = it
            thread.execute { run(it) }
        }
    }

    private fun run(speech: Speech) {
        try {
            val track = open()
            try {
                playAll(track, speech)
            } finally {
                track.release()
            }
        } catch (_: RuntimeException) {
            // The words are still on the lens. Told too early, the end of the sound would stop them.
            while (speech.wanted && next(speech) != null) Unit
        }
        if (speech.wanted) played(speech.number)
    }

    private fun playAll(track: AudioTrack, speech: Speech) {
        track.play()
        var frames = 0
        while (speech.wanted) {
            val pcm = next(speech) ?: break
            frames += write(track, pcm, speech)
        }
        // The last piece is only played when the buffer behind it is full.
        if (speech.wanted) write(track, ShortArray(track.bufferSizeInFrames), speech)
        val until = SystemClock.elapsedRealtime() + LAST_PIECE_MS
        while (speech.wanted && track.playbackHeadPosition < frames && SystemClock.elapsedRealtime() < until) Thread.sleep(SLEEP_MS)
    }

    /**
     * Null = that was all. Between two sentences the hub may think for long, but when the line is lost the rest
     * may never come.
     */
    private fun next(speech: Speech) =
        speech.pieces.poll(NOTHING_COMES_MS, TimeUnit.MILLISECONDS)?.takeIf { it.isNotEmpty() }

    /** In small steps,so that a stop is heard at once. */
    private fun write(track: AudioTrack, pcm: ShortArray, speech: Speech): Int {
        var done = 0
        while (speech.wanted && done < pcm.size) {
            val count = track.write(pcm, done, minOf(STEP, pcm.size - done))
            check(count > 0) { "write error $count" }
            done += count
        }
        return done
    }

    private fun open(): AudioTrack {
        val format = AudioFormat.Builder()
            .setSampleRate(RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        return AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(AudioTrack.getMinBufferSize(RATE, format.channelMask, format.encoding))
            .build()
            .apply { setStartThresholdInFrames(STEP) }
    }

    private companion object {
        val END = ShortArray(0)
        const val RATE = 16_000

        /** 20 ms. */
        const val STEP = 320
        const val NOTHING_COMES_MS = 30_000L
        const val LAST_PIECE_MS = 2_000L
        const val SLEEP_MS = 10L
    }
}
