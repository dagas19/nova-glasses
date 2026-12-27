package io.github.dagas19.glasses.probe

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder.AudioSource
import android.os.SystemClock

/** [asIndex]: the mask counts channels instead of naming places. */
class MicLayout(val mask: Int, val asIndex: Boolean = false) {
    val channels = Integer.bitCount(mask)

    override fun toString() = (if (asIndex) "index 0x" else "mask 0x") + Integer.toHexString(mask)
}

/** One way to open the microphone. The next layout is only used when the one before is refused. */
class MicWay(val label: String, val source: Int, val rate: Int, val layouts: List<MicLayout>)

private val mono = listOf(MicLayout(AudioFormat.CHANNEL_IN_MONO))

/** Best first: the first one that gives real sound wins. */
val micWays = listOf(
    MicWay("Mic 8 ch", AudioSource.MIC, 16000, listOf(MicLayout(0x6000FC), MicLayout(0xFF, asIndex = true))),
    MicWay("Call 16k", AudioSource.VOICE_COMMUNICATION, 16000, mono),
    MicWay("Mic 4 ch", AudioSource.MIC, 16000, listOf(MicLayout(60), MicLayout(0xF, asIndex = true))),
    MicWay("Mic 16k", AudioSource.MIC, 16000, mono),
    MicWay("Mic 48k", AudioSource.MIC, 48000, mono),
    MicWay("Voice 16k", AudioSource.VOICE_RECOGNITION, 16000, mono),
)

/** A running recorder that gives out only [Levels], never sound. Always close it. */
class Microphone private constructor(
    private val way: MicWay,
    val layout: MicLayout,
    private val recorder: AudioRecord,
    /** Why earlier layouts were refused. */
    val refused: List<String>,
    private val startedAt: Long,
) : AutoCloseable {
    private val buffer = ShortArray(way.rate / 50 * layout.channels)
    val silenced: Boolean? get() = recorder.activeRecordingConfiguration?.isClientSilenced

    fun msSinceStart() = SystemClock.elapsedRealtime() - startedAt

    fun newLevels() = Levels(layout.channels, way.rate)

    /** Adds what is there now. Never waits long: a dead microphone must not hang the page. */
    fun readInto(levels: Levels): Boolean {
        val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
        check(count >= 0) { "read error $count" }
        if (count == 0) Thread.sleep(5)
        levels.add(buffer, count)
        return count > 0
    }

    override fun close() {
        buffer.fill(0)
        recorder.release()
    }

    companion object {
        fun open(way: MicWay): Microphone {
            val refused = mutableListOf<String>()
            for (layout in way.layouts) {
                try {
                    return start(way, layout, refused)
                } catch (e: Exception) {
                    refused += "$layout: ${e.message ?: e}"
                }
            }
            error(refused.joinToString("; "))
        }

        @SuppressLint("MissingPermission") // Without the permission this throws, and the page shows it.
        private fun start(way: MicWay, layout: MicLayout, refused: List<String>): Microphone {
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val oneSecond = way.rate * 2 * layout.channels
            val recorder = if (layout.asIndex) {
                val format = AudioFormat.Builder().setSampleRate(way.rate).setEncoding(encoding)
                    .setChannelIndexMask(layout.mask).build()
                AudioRecord.Builder().setAudioSource(way.source).setAudioFormat(format)
                    .setBufferSizeInBytes(oneSecond).build()
            } else {
                // The older call, because it is the one proven on these glasses with the odd masks.
                AudioRecord(way.source, way.rate, layout.mask, encoding, oneSecond)
            }
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED) { "not opened" }
                val startedAt = SystemClock.elapsedRealtime()
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "did not start" }
                return Microphone(way, layout, recorder, refused, startedAt)
            } catch (e: Exception) {
                recorder.release()
                throw e
            }
        }
    }
}

/** Per channel, ready for the report. */
fun levelValues(levels: Levels, prefix: String = ""): Array<Pair<String, Any?>> {
    val all = 0 until levels.channels
    return arrayOf(
        prefix + "frames" to levels.frames,
        prefix + "peak" to all.map(levels::peak),
        prefix + "rms" to all.map(levels::rms),
        prefix + "rms_db" to all.map { Levels.decibel(levels.rms(it)) },
        prefix + "zero_share" to all.map(levels::zeroShare),
    )
}
