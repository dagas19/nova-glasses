package io.github.dagas19.glasses.mic

import android.media.AudioFormat
import android.media.MediaRecorder.AudioSource

const val PIECE_MS = 40
const val SOUND_RATE = 16_000

/** One way to open the microphone. [raw] = the channels that carry a microphone as it is, not cleaned. */
class MicWay(val name: String, val mask: Int, val rate: Int, val raw: List<Int>) {
    val source = AudioSource.MIC
    val channels = Integer.bitCount(mask)

    /** Samples of all channels together in one piece. */
    val pieceSize = rate * PIECE_MS / 1000 * channels
}

/**
 * Best first. In the 8 channels 0 and 1 are cleaned, 2 to 5 are the four microphones, 6 and 7 what the speaker plays.
 * The 4 channels are the first half of them. The source for calls is not here: it is made for the wearer's
 * voice, and captions need the others.
 */
val micWays = listOf(
    MicWay("mic8", 0x6000FC, SOUND_RATE, raw = listOf(2, 3, 4, 5)),
    MicWay("mic4", 60, SOUND_RATE, raw = listOf(2, 3)),
    MicWay("mic1", AudioFormat.CHANNEL_IN_MONO, SOUND_RATE, raw = listOf(0)),
    MicWay("mic1-48k", AudioFormat.CHANNEL_IN_MONO, 48_000, raw = listOf(0)),
)

/** An open recorder. */
interface Recorder : AutoCloseable {
    /** The last piece: one sample of each channel, then the next moment. The next piece is written over it. */
    val piece: ShortArray

    /** Waits for one piece. Gives when its first sample was heard, or null when it did not come in time. */
    fun next(): Long?

    /** Another app has the microphone: the system gives it all the sound and us only zeros. */
    fun silenced(): Boolean
}

fun interface Recorders {
    /** Throws when the system refuses. */
    fun open(way: MicWay): Recorder
}
