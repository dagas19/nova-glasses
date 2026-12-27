package io.github.dagas19.glasses.speaker

/** Plays spoken answers, 16 kHz, one channel. No call waits. */
interface Speaker {
    /** Starts with the first piece of a [number]. An empty [pcm] = that was all. */
    fun play(number: Int, pcm: ShortArray)

    fun stop()
}

/** Nova must not hear herself: what the microphone hears while she speaks stays on the glasses. Any thread may ask. */
class OwnVoice {
    @Volatile
    private var speaks = false

    @Volatile
    private var quietFrom = Long.MIN_VALUE

    fun begins() {
        speaks = true
    }

    fun ends(atMs: Long) {
        quietFrom = atMs + ECHO_MS
        speaks = false
    }

    /** [atMs] = when it was heard. */
    fun covers(atMs: Long) = speaks || atMs < quietFrom

    private companion object {
        const val ECHO_MS = 300
    }
}
