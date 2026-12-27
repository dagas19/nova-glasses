package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.wire.Listen

/** A microphone that fails again and again is asked less and less. */
private val nameAgainMs = listOf(20_000L, 60_000L)

/** Open for this long = it works. One without sound opens too, and closes after some seconds. */
private const val WORKS_MS = 20_000L

internal enum class MicrophoneNews { AS_ASKED, OPENED_ELSEWHERE, LOST }

/** Keeps the microphone and what the hub listens for in step with what the lens wants. */
internal class Listening(private val out: (LensEffect) -> Unit) {
    /** The microphone itself said so. */
    var open = false
        private set

    /** What the microphone was asked for last. The answers to asking may come later. */
    private var asked = false
    private var opening = false
    private var closing = false
    private var told = Listen(on = false)
    private var nameAgainAt = 0L
    private var openedAt = 0L
    private var failures = 0

    /** [captions] = a translation runs. [name] = the glasses should hear "Nova". */
    fun follow(options: Options, captions: Boolean, name: Boolean, now: Long) {
        val wanted = captions || name && now >= nameAgainAt
        if (asked && !wanted) close()
        // A microphone that can not open must not open an engine stream again and again.
        val on = captions || wanted && open
        tell(
            if (on) Listen(on = true, options.spoken, options.read, captions = captions, nova = options.nova)
            else Listen(on = false),
        )
        if (wanted && !asked) {
            out(LensEffect.Microphone(true))
            asked = true
            opening = true
        }
    }

    /** When a microphone that failed is asked again. */
    fun nextTimes(name: Boolean): List<Long> = listOfNotNull(nameAgainAt.takeIf { name && !asked })

    /** A hub that was away has forgotten it. */
    fun tellAgain() {
        if (told.on) out(LensEffect.Send(told))
    }

    fun changed(isOpen: Boolean, now: Long): MicrophoneNews {
        if (isOpen && !open) openedAt = now
        if (!isOpen && open && now - openedAt >= WORKS_MS) failures = 0
        open = isOpen
        return if (isOpen) opened() else closed(now)
    }

    private fun opened(): MicrophoneNews {
        val ours = opening
        opening = false
        closing = false
        if (asked) return MicrophoneNews.AS_ASKED
        if (ours) {
            close()
            return MicrophoneNews.AS_ASKED
        }
        asked = true
        return MicrophoneNews.OPENED_ELSEWHERE
    }

    private fun closed(now: Long): MicrophoneNews {
        // The answer to our own closing may come after the next opening was asked for.
        if (closing || !asked) {
            closing = false
            return MicrophoneNews.AS_ASKED
        }
        asked = false
        opening = false
        nameAgainAt = now + nameAgainMs[failures.coerceAtMost(nameAgainMs.lastIndex)]
        failures++
        return MicrophoneNews.LOST
    }

    private fun close() {
        out(LensEffect.Microphone(false))
        asked = false
        closing = true
    }

    private fun tell(l: Listen) {
        if (l == told) return
        told = l
        out(LensEffect.Send(l))
    }
}
