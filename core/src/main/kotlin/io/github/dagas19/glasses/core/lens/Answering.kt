package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.wire.Nova

private const val STAYS_MS = 12_000L

/** What Nova was asked and what she says, over the screen that was there. */
internal class Answering(private val widths: FontWidths) {
    private var nova: Nova? = null
    private var text = SentText("", "", emptyList(), "", 0)
    private var closed: Int? = null
    private var activeAt = 0L

    /** Null = the page with the newest words. */
    private var turned: Int? = null

    /** The id of the answer that is heard now. */
    var speaking: Int? = null
        private set

    val shown get() = nova != null
    val asking get() = nova?.say?.isEmpty() == true
    val done get() = nova?.done == true
    val pages get() = widths.pagesOf(text).size
    val page get() = turned ?: (pages - 1)

    /** Null = it stays: there is more to come. */
    val closeAt get() = nova?.takeIf { it.done && speaking == null }?.let { activeAt + STAYS_MS }

    /** False for an answer the wearer has closed. */
    fun take(m: Nova, now: Long): Boolean {
        if (m.id == closed) return false
        if (m.id != nova?.id) turned = null
        nova = m
        text = SentText(
            id = "",
            title = clean(m.ask),
            paragraphs = m.say.ifEmpty { "…" }.lines().map(::clean).filter { it.isNotEmpty() },
            came = "",
            untilMs = 0,
        )
        activeAt = now
        return true
    }

    /** After its sound, or a stop, the hub sends nothing more of an answer. */
    fun speaking(id: Int, on: Boolean, now: Long) {
        speaking = id.takeIf { on }
        activeAt = now
        if (!on && id == nova?.id) cut(now)
    }

    /** The rest of it will not come any more. */
    fun cut(now: Long) {
        val cut = nova?.takeIf { !it.done } ?: return
        nova = cut.copy(done = true)
        activeAt = now
    }

    fun nextPage(now: Long) {
        activeAt = now
        if (pages > 1) turned = (page + 1) % pages
    }

    /** Its time is over. After a lost line the same answer may come once more. */
    fun leave() {
        nova = null
    }

    /** The wearer does not want it any more. Gives the id of the answer that was open. */
    fun close(): Int? {
        closed = nova?.id ?: return null
        nova = null
        return closed
    }

    fun draw(p: Page) = p.sentText(text, page)
}
