package io.github.dagas19.glasses.core.wire

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class FrameKind(val code: Byte) { SOUND_PCM(1), SOUND_OPUS(2), PICTURE_PART(3) }

/**
 * A binary message. Byte 0 = kind, byte 1 = 0, bytes 2-5 = [number], bytes 6-13 = [atMs], then [data].
 * Numbers in the head have the big end first. [atMs] = when the first sample was heard.
 */
class Frame(val kind: FrameKind, val number: Int, val atMs: Long, val data: ByteArray) {

    fun toBytes(): ByteArray = ByteBuffer.allocate(HEAD + data.size)
        .put(kind.code).put(0).putInt(number).putLong(atMs).put(data).array()

    /** The samples of a [FrameKind.SOUND_PCM] frame. */
    fun pcm(): ShortArray {
        check(kind == FrameKind.SOUND_PCM) { "$kind holds no plain samples" }
        val samples = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(samples.remaining()).also(samples::get)
    }

    companion object {
        const val HEAD = 14

        fun sound(number: Int, atMs: Long, pcm: ShortArray): Frame {
            val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            data.asShortBuffer().put(pcm)
            return Frame(FrameKind.SOUND_PCM, number, atMs, data.array())
        }

        /** Null when the kind is not known here. */
        fun read(bytes: ByteArray): Frame? {
            require(bytes.size >= HEAD) { "a frame of ${bytes.size} bytes has no full head" }
            val head = ByteBuffer.wrap(bytes)
            val code = head.get()
            val kind = FrameKind.entries.find { it.code == code } ?: return null
            head.get()
            return Frame(kind, head.getInt(), head.getLong(), bytes.copyOfRange(HEAD, bytes.size))
        }
    }
}
