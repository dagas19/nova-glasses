package io.github.dagas19.glasses.mic

import io.github.dagas19.glasses.core.wire.Quiet

interface SoundOut {
    /** One stream, 16 kHz, for the hub. */
    fun sound(pcm: ShortArray, atMs: Long)

    /** The four microphones, each for itself, for the direction. */
    fun raw(raw: Array<ShortArray>, atMs: Long)

    fun quiet(q: Quiet)
}

/** From the recorder's pieces to what leaves the glasses. After 2 s without a voice nothing does. */
class SoundPath(private val way: MicWay, startMs: Long, private val out: SoundOut) {
    private class Piece(val pcm: ShortArray, val atMs: Long)

    private val gate = VoiceGate()
    private val louder = Louder()
    private val kept = ArrayDeque<Piece>()
    private var lastVoice = startMs

    /** The next length of this pause that the hub hears about, null before the first voice. */
    private var tellAtMs: Int? = null

    var quietMs = 0L
        private set

    var sent = 0L
        private set

    fun piece(samples: ShortArray, atMs: Long) {
        val raw = split(samples)
        if (raw.size == MICROPHONES) out.raw(raw, atMs)
        val heard = average(raw)
        val pcm = louder.make(heard)
        if (gate.hasVoice(heard)) {
            lastVoice = atMs + PIECE_MS
            tellAtMs = TELL_EVERY_MS
        }
        quietMs = atMs + PIECE_MS - lastVoice

        kept += Piece(pcm, atMs)
        if (quietMs <= SEND_ON_MS) {
            kept.forEach { out.sound(it.pcm, it.atMs) }
            sent += kept.size
            kept.clear()
        } else if (kept.size > KEEP_PIECES) {
            kept.removeFirst()
        }
        val tellAt = tellAtMs
        if (tellAt != null && quietMs in tellAt..SEND_ON_MS) {
            tellAtMs = tellAt + TELL_EVERY_MS
            out.quiet(Quiet(lastVoice, quietMs.toInt()))
        }
    }

    private fun split(samples: ShortArray): Array<ShortArray> = Array(way.raw.size) { i ->
        ShortArray(samples.size / way.channels) { samples[it * way.channels + way.raw[i]] }
    }

    /** All microphones together, brought down to 16 kHz. Not rounded: a quiet voice is only a few steps high. */
    private fun average(raw: Array<ShortArray>): FloatArray {
        val step = way.rate / SOUND_RATE
        return FloatArray(raw[0].size / step) { at ->
            var sum = 0
            for (channel in raw) for (i in 0 until step) sum += channel[at * step + i]
            sum.toFloat() / (raw.size * step)
        }
    }

    companion object {
        private const val MICROPHONES = 4
        private const val SEND_ON_MS = 2000

        /** At least half a second, so that the first word is whole. */
        private const val KEEP_PIECES = 13

        /** The hub ends a phrase in a pause. When it may not do so yet, it does at one of the next times. */
        private const val TELL_EVERY_MS = 200
    }
}
