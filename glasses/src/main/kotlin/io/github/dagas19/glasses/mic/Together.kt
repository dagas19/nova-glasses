package io.github.dagas19.glasses.mic

/** Joins [pieces] of sound into one, so that the radio can rest between them. Only the ear's thread calls it. */
class Together(private val out: (pcm: ShortArray, atMs: Long) -> Unit) {
    @Volatile
    var pieces = 1

    private val waiting = mutableListOf<ShortArray>()
    private var firstMs = 0L

    fun add(pcm: ShortArray, atMs: Long) {
        // One time stands for all of it, so there may be no hole inside.
        if (waiting.isNotEmpty() && atMs - firstMs >= (waiting.size + 1) * PIECE_MS) flush()
        if (waiting.isEmpty()) firstMs = atMs
        waiting += pcm
        if (waiting.size >= pieces) flush()
    }

    fun flush() {
        if (waiting.isEmpty()) return
        val all = ShortArray(waiting.sumOf { it.size })
        var at = 0
        for (pcm in waiting) {
            pcm.copyInto(all, at)
            at += pcm.size
        }
        waiting.clear()
        out(all, firstMs)
    }
}
