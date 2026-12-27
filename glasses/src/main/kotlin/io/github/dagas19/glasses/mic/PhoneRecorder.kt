package io.github.dagas19.glasses.mic

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.os.SystemClock

/** The real microphone. Always close it. */
class PhoneRecorder private constructor(private val way: MicWay, private val recorder: AudioRecord) : Recorder {
    override val piece = ShortArray(way.pieceSize)
    private var filled = 0
    private var framesBefore = 0L
    private val stamp = AudioTimestamp()

    /** Asks and sleeps in turns: a dead microphone must not hang the thread. */
    override fun next(): Long? {
        val until = SystemClock.elapsedRealtime() + WAIT_MS
        while (filled < piece.size) {
            val count = recorder.read(piece, filled, piece.size - filled, AudioRecord.READ_NON_BLOCKING)
            check(count >= 0) { "read error $count" }
            filled += count
            if (count > 0) continue
            if (SystemClock.elapsedRealtime() > until) return null
            Thread.sleep(SLEEP_MS)
        }
        filled = 0
        val first = framesBefore
        framesBefore += piece.size / way.channels
        val known = recorder.getTimestamp(stamp, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS
        return if (known) {
            heardAt(first, stamp.framePosition, stamp.nanoTime, way.rate)
        } else {
            SystemClock.elapsedRealtime() - PIECE_MS
        }
    }

    override fun silenced(): Boolean = recorder.activeRecordingConfiguration?.isClientSilenced == true

    override fun close() {
        piece.fill(0)
        recorder.release()
    }

    companion object {
        private const val WAIT_MS = 200
        private const val SLEEP_MS = 10L

        @SuppressLint("MissingPermission") // Without the permission the recorder does not open, and that is checked.
        fun open(way: MicWay): Recorder {
            val oneSecond = way.rate * 2 * way.channels
            // The older call, because it is the one proven on these glasses with the odd masks.
            val recorder = AudioRecord(way.source, way.rate, way.mask, AudioFormat.ENCODING_PCM_16BIT, oneSecond)
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED) { "not opened" }
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "did not start" }
                return PhoneRecorder(way, recorder)
            } catch (e: RuntimeException) {
                recorder.release()
                throw e
            }
        }
    }
}

/** When [frame] was heard, in ms: the system knows the time [stampNano] of one other frame. */
fun heardAt(frame: Long, stampFrame: Long, stampNano: Long, rate: Int): Long =
    (stampNano + (frame - stampFrame) * 1_000_000_000L / rate) / 1_000_000L
