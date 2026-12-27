package io.github.dagas19.glasses.probe

import android.content.Context

/** What a page may ask from the app around it. */
interface Host {
    val context: Context
    val report: Report

    /** False while something else, or nothing, is on the lens. */
    val onScreen: Boolean
    val address: String?

    fun fontCanShow(text: String): Boolean
    fun redraw()
    fun finish(summary: String)
    fun startAgain()
    fun askForMicrophone()

    /** Runs off the main thread; a failure is shown on the page. */
    fun background(owner: Page, work: () -> Unit)

    /** Runs on the main thread, and only if the page is still open. */
    fun ui(owner: Page, work: () -> Unit)
    fun load(key: String): String?
    fun save(key: String, value: String?)
}

/** One thing to test. All calls come on the main thread and may throw: the app shows the reason. */
abstract class Page(protected val host: Host, val name: String) {
    /** True from [enter] to [leave]. */
    @Volatile
    var open = false

    open val realPixels get() = false
    open val hasFooter get() = true
    open val keepsScreenOn get() = true

    /** Off where a double tap is part of the test or can happen by accident. */
    open val doubleTapSkips get() = true

    abstract fun draw(scene: Scene)
    open fun enter() = Unit
    open fun leave() = Unit
    open fun onMove(move: Move) = Unit
    open fun onShown() = Unit
    open fun onMicrophoneAnswer(allowed: Boolean) = Unit

    /** Every key event, before it is joined into a move. */
    open fun onRawKey(text: String) = Unit

    /** Five times a second while the page is on the lens. */
    open fun tick() = Unit

    protected fun background(work: () -> Unit) = host.background(this, work)

    protected fun ui(work: () -> Unit) = host.ui(this) {
        work()
        host.redraw()
    }
}

/** A yes or no question: tap or swipe. */
fun Move.yesNo(): Boolean? = when (this) {
    Move.TAP -> true
    Move.FORWARD, Move.BACK -> false
    else -> null
}

const val YES_NO = "Tap = yes. Swipe = no."

fun footer(number: Int, page: Page) =
    "${number + 1} of 9" + if (page.doubleTapSkips) "     Double tap = skip" else ""
