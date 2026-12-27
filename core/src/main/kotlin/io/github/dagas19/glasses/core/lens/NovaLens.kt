package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Clear
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.Settings
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Trouble
import io.github.dagas19.glasses.core.wire.Who

private const val GLANCE_MS = 10_000L
private const val READ_MS = 20_000L
private const val IN_USE_MS = 600_000L
private const val MARK_MS = 600L
private const val TEXT_EVERY_MS = 100L
private const val NOBODY_MS = 10_000L
private const val LINK_LOST_MS = 2_000L

/** Not a fault: the engine rests until somebody speaks. */
private const val ENGINE_QUIET = "engine_quiet"
private const val WELCOMED = "welcomed"

private enum class Screen { HELLO, THREE_MOVES, HOME, SENT_TEXT, TRANSLATE, STATUS, SETTINGS }

/** The flat row. The first two screens and an open text are not in it. */
private val row = listOf(Screen.HOME, Screen.TRANSLATE, Screen.STATUS)

private enum class Talk { READY, RUNNING, PAUSED }

/** All screens and moves of v0.1. */
class NovaLens(private val widths: FontWidths) : Lens {
    private val effects = mutableListOf<LensEffect>()
    private var now = 0L
    private var shown = Scene()

    private var displayOn = true

    /** The display itself said that it is on. [displayOn] is true from the moment we ask for it. */
    private var lit = false
    private var screen = Screen.HOME
    private var activeAt = 0L
    private var offAt = 0L
    private var mark: Move? = null
    private var markUntil = 0L
    private var tickAt: Long? = null

    private var options = Options(emptyMap())
    private var option = Option.BRIGHTNESS
    private var changing = false

    private var time = ""
    private var charge: Charge? = null
    private var link = Link.SEARCHING
    private var linkLostAt = 0L

    private var newest: SentText? = null
    private var opened: SentText? = null
    private var page = 0
    private var justCame = false

    private val captions = Captions(widths)
    private var laidAt = 0L
    private var talk = Talk.READY
    private var whyPaused: Notice? = null
    private var trouble: String? = null
    private var engineWaits = false
    private var voiceAt = 0L

    private var microphoneOpen = false
    private var opening = false
    private var closing = false

    override fun scene() = shown

    override fun on(e: LensEvent): List<LensEffect> {
        now = e.atMs
        // A move that comes just before its tick still counts for the screen the wearer saw.
        if (e !is LensEvent.Moved && e !is LensEvent.Started) timePasses()
        when (e) {
            is LensEvent.Started -> started(e.saved)
            is LensEvent.Moved -> moved(e.move)
            is LensEvent.FromHub -> fromHub(e.event)
            is LensEvent.Heard -> if (talk == Talk.RUNNING) {
                captions.heard(e.tag)
                if (e.tag.place.now != null) voiceAt = now
            }
            is LensEvent.Microphone -> microphone(e.open, e.trouble)
            is LensEvent.Display -> {
                lit = e.on
                if (e.on) wake() else goOff(bySystem = true)
            }
            is LensEvent.Battery -> charge = Charge(e.percent, e.charging)
            is LensEvent.TimeOfDay -> time = e.text
            is LensEvent.Tick -> tickAt = null
        }
        if (captions.changed && (e is LensEvent.Moved || now >= laidAt + TEXT_EVERY_MS)) layCaptions()
        seeNewest()
        shown = draw()
        askForTick()
        return effects.toList().also { effects.clear() }
    }

    private fun started(saved: Map<String, String>) {
        options = Options(saved)
        captions.size = options.size
        screen = if (WELCOMED in saved) Screen.HOME else Screen.HELLO
        activeAt = now
        linkLostAt = now
        effects += LensEffect.Brightness(options.brightness / BRIGHTEST.toFloat())
    }

    // Moves

    private fun moved(move: Move) {
        if (!displayOn) {
            if (move == Move.TAP) {
                effects += LensEffect.Display(true)
                wake()
            }
            return
        }
        val before = draw(withMark = false)
        activeAt = now
        justCame = false
        mark = null
        when (move) {
            Move.TAP -> tap()
            Move.DOUBLE_TAP -> doubleTap()
            Move.FORWARD -> swipe(1)
            Move.BACK -> swipe(-1)
            Move.LONG_PRESS -> Unit
        }
        if (captions.changed) layCaptions()
        if (displayOn && draw(withMark = false) == before) {
            mark = move
            markUntil = now + MARK_MS
        }
    }

    private fun tap() {
        when (screen) {
            Screen.HELLO -> screen = Screen.THREE_MOVES
            Screen.THREE_MOVES -> {
                effects += LensEffect.Save(WELCOMED, "yes")
                screen = Screen.HOME
            }
            Screen.HOME -> newest?.let {
                opened = it
                page = 0
                screen = Screen.SENT_TEXT
            }
            Screen.SENT_TEXT -> opened?.let { page = (page + 1) % widths.pagesOf(it).size.coerceAtLeast(1) }
            Screen.TRANSLATE -> when {
                talk == Talk.RUNNING -> pause(null)
                link != Link.NOT_PAIRED -> listen(openMicrophone = true)
            }
            Screen.STATUS -> {
                option = Option.BRIGHTNESS
                changing = false
                screen = Screen.SETTINGS
            }
            Screen.SETTINGS -> changing = !changing
        }
    }

    private fun doubleTap() {
        when (screen) {
            Screen.HELLO, Screen.HOME -> goOff(bySystem = false)
            Screen.THREE_MOVES -> screen = Screen.HELLO
            Screen.SENT_TEXT, Screen.STATUS -> screen = Screen.HOME
            Screen.TRANSLATE -> if (talk == Talk.READY) screen = Screen.HOME else stop()
            Screen.SETTINGS -> if (changing) changing = false else screen = Screen.STATUS
        }
    }

    private fun swipe(step: Int) {
        when {
            screen == Screen.HELLO -> if (step > 0) screen = Screen.THREE_MOVES
            screen == Screen.THREE_MOVES -> if (step < 0) screen = Screen.HELLO
            screen == Screen.TRANSLATE && talk != Talk.READY -> if (step > 0) captions.newer() else captions.older()
            screen == Screen.SETTINGS && changing -> change(step)
            screen == Screen.SETTINGS -> neighbour(Option.entries, option, step)?.let { option = it }
            screen in row -> neighbour(row, screen, step)?.let { screen = it }
        }
    }

    private fun change(step: Int) {
        if (!options.change(option, step)) return
        effects += options.save(option)
        if (option == Option.SIZE) captions.size = options.size
        if (option == Option.BRIGHTNESS) effects += LensEffect.Brightness(options.brightness / BRIGHTEST.toFloat())
    }

    // The display

    private fun wake() {
        if (displayOn) return
        displayOn = true
        activeAt = now
        val inUse = now - offAt <= IN_USE_MS
        if (!inUse && talk == Talk.PAUSED) stop()
        val welcoming = screen == Screen.HELLO || screen == Screen.THREE_MOVES
        if (!welcoming && (!inUse || screen == Screen.HOME)) screen = Screen.TRANSLATE
    }

    private fun goOff(bySystem: Boolean) {
        if (!displayOn) return
        displayOn = false
        lit = false
        offAt = now
        mark = null
        justCame = false
        if (!bySystem) effects += LensEffect.Display(false)
        if (talk == Talk.RUNNING) pause(null)
    }

    /** Null = this screen stays. */
    private fun restAt(): Long? = when {
        talk == Talk.RUNNING -> null
        screen == Screen.STATUS || screen == Screen.HOME && !justCame -> activeAt + GLANCE_MS
        screen == Screen.TRANSLATE && talk == Talk.READY -> activeAt + GLANCE_MS
        else -> activeAt + READ_MS
    }

    // The talk

    /** Listening begins only here: after a tap, or when the wearer opened the microphone at the computer. */
    private fun listen(openMicrophone: Boolean) {
        if (talk == Talk.READY) captions.clear() else captions.seal()
        captions.newest()
        talk = Talk.RUNNING
        whyPaused = null
        engineAnswered()
        linkLostAt = now
        sendListen()
        if (openMicrophone) {
            effects += LensEffect.Microphone(true)
            opening = true
        }
    }

    private fun sendListen() {
        effects += LensEffect.Send(Listen(on = true, from = options.spoken, to = options.read))
    }

    /** No message says that a trouble is over: the next words do. */
    private fun engineAnswered() {
        trouble = null
        engineWaits = false
        voiceAt = now
    }

    private fun pause(why: Notice?) {
        if (talk == Talk.RUNNING) closeMicrophone()
        talk = Talk.PAUSED
        whyPaused = why
        captions.silent()
        captions.newest()
        activeAt = now
    }

    private fun stop() {
        if (talk == Talk.RUNNING) closeMicrophone()
        talk = Talk.READY
        whyPaused = null
        captions.clear()
    }

    private fun closeMicrophone() {
        if (microphoneOpen || opening) {
            effects += LensEffect.Microphone(false)
            closing = true
        }
        effects += LensEffect.Send(Listen(on = false))
    }

    private fun microphone(open: Boolean, problem: String?) {
        microphoneOpen = open
        if (open) {
            closing = false
            if (talk != Talk.RUNNING) {
                if (opening) {
                    effects += LensEffect.Microphone(false)
                    closing = true
                } else {
                    openedElsewhere()
                }
            }
            opening = false
            return
        }
        // The answer to our own closing may come after the next opening was asked for.
        if (closing && problem == null) {
            closing = false
            return
        }
        opening = false
        if (talk == Talk.RUNNING) pause(problem?.let { Notice("The microphone is off.", clean(it)) })
    }

    private fun openedElsewhere() {
        if (!displayOn) {
            effects += LensEffect.Display(true)
            wake()
        }
        screen = Screen.TRANSLATE
        listen(openMicrophone = false)
    }

    private fun layCaptions() {
        captions.lay(now)
        laidAt = now
    }

    // The hub

    private fun fromHub(e: HubEvent) {
        when (e) {
            is HubEvent.Message -> message(e.message)
            is HubEvent.LinkChanged -> {
                val was = link
                link = e.link
                if (was == Link.CONNECTED && link != Link.CONNECTED) linkLostAt = now
                val back = was != Link.CONNECTED && link == Link.CONNECTED
                if (back && talk == Talk.RUNNING) sendListen()
            }
            is HubEvent.SoundLost -> if (talk == Talk.RUNNING) captions.gap()
        }
    }

    private fun message(m: ToGlasses) {
        when (m) {
            is Line -> if (talk != Talk.READY) {
                captions.line(m, now)
                engineAnswered()
            }
            is Who -> if (talk != Talk.READY) {
                captions.people(m.people)
                engineAnswered()
            }
            is Sync -> {
                if (talk != Talk.READY) captions.sync(m.people, m.lines, now)
                newest = newest?.takeIf { old -> m.cards.any { it.id == old.id } }
                m.cards.lastOrNull()?.let(::put)
            }
            is Put -> put(m.card)
            is Clear -> {
                if (newest?.id == m.id) newest = null
                if (screen == Screen.SENT_TEXT && opened?.id == m.id) screen = Screen.HOME
            }
            is Settings -> m.captionSize?.let {
                options.size = CaptionSize.near(it)
                captions.size = options.size
                effects += options.save(Option.SIZE)
            }
            is Trouble -> if (m.what == ENGINE_QUIET) engineWaits = true else trouble = clean(m.say)
            else -> Unit
        }
    }

    /** Whatever a card says or claims to be, here it is only text. */
    private fun put(card: Card) {
        val old = newest?.takeIf { it.id == card.id }
        val text = SentText(
            id = card.id,
            title = clean(card.title.orEmpty()),
            paragraphs = card.text.orEmpty().lines().map(::clean).filter { it.isNotEmpty() },
            came = old?.came ?: time,
            untilMs = old?.untilMs ?: (now + card.ttl * 1000L),
        )
        if (old != null && old.title == text.title && old.paragraphs == text.paragraphs) return
        newest = text
        if (!displayOn) {
            effects += LensEffect.Display(true)
            displayOn = true
            if (screen != Screen.HELLO && screen != Screen.THREE_MOVES) screen = Screen.HOME
            activeAt = now
        }
        if (screen == Screen.HOME) {
            activeAt = now
            justCame = true
        }
    }

    private fun seeNewest() {
        val text = newest?.takeIf { lit && screen == Screen.HOME && !it.seen } ?: return
        newest = text.copy(seen = true)
        effects += LensEffect.Send(Got(text.id, "shown", now))
    }

    // Time

    private fun timePasses() {
        captions.timePasses(now)
        newest = newest?.takeIf { now < it.untilMs }
        if (captions.readingOlder && now >= activeAt + READ_MS) captions.newest()
        if (displayOn && restAt()?.let { now >= it } == true) goOff(bySystem = false)
    }

    /** At rest there is no timer at all. A tick that comes too early does no harm, so one is not moved to later. */
    private fun askForTick() {
        val next = if (displayOn) nextTimes().filter { it > now }.minOrNull() else null
        val asked = tickAt
        if (next == asked || next != null && asked != null && asked in (now + 1)..next) return
        tickAt = next
        effects += LensEffect.TickAt(next)
    }

    private fun nextTimes(): List<Long> = buildList {
        restAt()?.let(::add)
        if (mark != null) add(markUntil)
        if (captions.changed) add(laidAt + TEXT_EVERY_MS)
        if (captions.readingOlder) add(activeAt + READ_MS)
        newest?.let { add(it.untilMs) }
        if (talk == Talk.RUNNING) {
            addAll(captions.nextTimes())
            if (captions.empty) add(voiceAt + NOBODY_MS)
            add(linkLostAt + LINK_LOST_MS)
        }
    }

    // The picture

    private fun draw(withMark: Boolean = true): Scene {
        if (!displayOn) return Scene()
        val p = Page(widths)
        when (screen) {
            Screen.HELLO -> {
                p.hello(link)
                p.foot(word(if (link == Link.CONNECTED) "" else "I keep trying"), "Tap to go on")
            }
            Screen.THREE_MOVES -> {
                p.threeMoves()
                p.foot(word("That is all"), "Tap to begin")
            }
            Screen.HOME -> {
                p.home(time, charge, newest)
                p.foot(word(wordsOf(link)), if (newest == null) "" else "Tap to open")
            }
            Screen.SENT_TEXT -> opened?.let {
                val pages = widths.pagesOf(it).size
                p.sentText(it, page)
                if (pages > 1) p.foot(word("Page ${page + 1} of $pages"), "Tap for the next page") else p.foot(word("Double tap to close"), "")
            }
            Screen.TRANSLATE -> p.translate()
            Screen.STATUS -> {
                p.status(charge, link)
                p.foot(word(""), "Tap for settings")
            }
            Screen.SETTINGS -> {
                p.settings(options, option, changing)
                p.foot(word(if (changing) "Swipe to change" else "Swipe to choose"), if (changing) "Tap when done" else "Tap to change")
            }
        }
        if (microphoneOpen) p.wave()
        if (newest?.seen == false && screen != Screen.HOME) p.dot(Look.RIGHT - 4, 470f, 8f)
        if (withMark && now < markUntil) mark?.let { p.heard(it) }
        return p.scene()
    }

    private fun word(usual: String) = when {
        !microphoneOpen -> usual
        talk == Talk.RUNNING && trouble == null && engineWaits -> "Waiting"
        talk == Talk.RUNNING && noticeNow() == null -> "Translating"
        else -> "Listening"
    }

    private fun Page.translate() {
        if (talk == Talk.READY) {
            if (link == Link.NOT_PAIRED) {
                noticeOf(link)?.let { notice(it) }
                foot(word("Translate"), "")
            } else {
                ready(options)
                foot(word(if (link == Link.CONNECTED) "" else wordsOf(link)), "Tap to start", act = true)
            }
            return
        }
        val notice = noticeNow()
        val base = notice?.let { captions.under(notice(it)) } ?: Look.BASE
        captions.draw(this, base, asleep = talk == Talk.PAUSED)
        if (talk == Talk.PAUSED) foot(word("Paused"), "Tap to go on", act = true) else foot(word("Starting"), "Tap to pause")
    }

    private fun noticeNow(): Notice? = when {
        talk == Talk.PAUSED -> whyPaused
        trouble != null -> Notice("No translation now.", trouble.orEmpty())
        link != Link.CONNECTED -> noticeOf(link).takeIf { now >= linkLostAt + LINK_LOST_MS }
        captions.empty && engineWaits -> Notice("Waiting for a voice.", "The words come when somebody speaks.")
        captions.empty && microphoneOpen && now >= voiceAt + NOBODY_MS -> Notice("I hear nobody.", "Go a little closer to the voice.")
        else -> null
    }

    /** Your move was heard, and there is nothing to change. */
    private fun Page.heard(move: Move) = when (move) {
        Move.FORWARD -> stroke(462.5f to 482f, 462.5f to 496f, width = 3f)
        Move.BACK -> stroke(17.5f to 482f, 17.5f to 496f, width = 3f)
        else -> stroke(436f to 507f, 455f to 507f, width = 3f)
    }
}
