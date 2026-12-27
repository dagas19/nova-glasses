package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Clear
import io.github.dagas19.glasses.core.wire.Do
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Hears
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.Settings
import io.github.dagas19.glasses.core.wire.Sync
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.Trouble
import io.github.dagas19.glasses.core.wire.Weather
import io.github.dagas19.glasses.core.wire.Who

private const val GLANCE_MS = 10_000L
private const val READ_MS = 20_000L
private const val IN_USE_MS = 600_000L
private const val MARK_MS = 600L
private const val TEXT_EVERY_MS = 100L
private const val NOBODY_MS = 10_000L
private const val LINK_LOST_MS = 2_000L
/** One step is hard to see, and nobody wants to say it six times. */
private const val SAID_STEPS = 2
private const val WEATHER_MS = 2 * 3_600_000L

/** Not a fault: the engine rests until somebody speaks. */
private const val ENGINE_QUIET = "engine_quiet"
private const val WELCOMED = "welcomed"

private enum class Screen { HELLO, THREE_MOVES, HOME, SENT_TEXT, TRANSLATE, STATUS, SETTINGS }

/** The flat row. The first two screens and an open text are not in it. */
private val row = listOf(Screen.HOME, Screen.TRANSLATE, Screen.STATUS)

private enum class Talk { READY, RUNNING, PAUSED }

/** All screens and moves. */
class NovaLens(private val widths: FontWidths) : Lens {
    private val effects = mutableListOf<LensEffect>()
    private var now = 0L
    private var shown = Scene()

    private var displayOn = true

    /** The display itself said that it is on. [displayOn] is true from the moment we ask for it. */
    private var lit = false
    private var worn = true
    private var screen = Screen.HOME
    private var activeAt = 0L
    private var movedAt = 0L

    /** Nothing happened for a while: the lens is as dark as it can still be read. */
    private var resting = false
    private var offAt = 0L
    private var mark: Move? = null
    private var markUntil = 0L
    private var tickAt: Long? = null

    private var options = Options(emptyMap())
    private var option = Option.BRIGHTNESS
    private var changing = false

    private var time = ""
    private var charge: Charge? = null
    private var outside: Int? = null
    private var outsideUntil = 0L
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

    private val listening = Listening(effects::add)
    private val answering = Answering(widths)

    private val welcoming get() = screen == Screen.HELLO || screen == Screen.THREE_MOVES
    private val nameWanted get() = options.nova && lit && worn && link == Link.CONNECTED && !welcoming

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
                if (e.on) wake() else goOff()
            }
            is LensEvent.Battery -> charge = Charge(e.percent, e.charging)
            is LensEvent.Worn -> worn = e.on
            is LensEvent.Speaking -> answering.speaking(e.id, e.on, now)
            is LensEvent.TimeOfDay -> time = e.text
            is LensEvent.Tick -> tickAt = null
        }
        listening.follow(options, captions = talk == Talk.RUNNING, name = nameWanted, now)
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
        chosenBrightness()
    }

    // Moves

    private fun moved(move: Move) {
        if (!displayOn) {
            if (move == Move.TAP) {
                effects += LensEffect.LightUp
                wake()
            }
            return
        }
        if (resting && talk == Talk.PAUSED && now - activeAt > IN_USE_MS) stop()
        val before = draw(withMark = false)
        active()
        movedAt = now
        justCame = false
        mark = null
        if (answering.shown) moveAnswer(move) else moveScreen(move)
        if (captions.changed) layCaptions()
        if (draw(withMark = false) == before) {
            mark = move
            markUntil = now + MARK_MS
        }
    }

    private fun moveAnswer(move: Move) {
        when (move) {
            Move.TAP -> {
                val speaking = answering.speaking
                when {
                    speaking != null -> effects += LensEffect.StopSpeaking(speaking)
                    answering.done && answering.pages == 1 -> dropAnswer()
                    else -> answering.nextPage(now)
                }
            }
            Move.DOUBLE_TAP -> dropAnswer()
            Move.FORWARD, Move.BACK, Move.LONG_PRESS -> Unit
        }
    }

    private fun moveScreen(move: Move) {
        when (move) {
            Move.TAP -> tap()
            Move.DOUBLE_TAP -> doubleTap()
            Move.FORWARD -> swipe(1)
            Move.BACK -> swipe(-1)
            Move.LONG_PRESS -> Unit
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
            Screen.TRANSLATE -> if (talk == Talk.RUNNING) pause(null) else startTalk()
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
            Screen.HELLO, Screen.HOME -> rest()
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
            screen == Screen.SETTINGS && changing -> change(option, step)
            screen == Screen.SETTINGS -> neighbour(Option.entries, option, step)?.let { option = it }
            screen in row -> neighbour(row, screen, step)?.let { screen = it }
        }
    }

    private fun change(option: Option, step: Int) {
        if (!options.change(option, step)) return
        effects += options.save(option)
        if (option == Option.SIZE) captions.size = options.size
        if (option == Option.BRIGHTNESS) chosenBrightness()
    }

    // The display

    private fun chosenBrightness() {
        effects += LensEffect.Brightness(options.brightness / BRIGHTEST.toFloat())
    }

    private fun active() {
        activeAt = now
        if (!resting) return
        resting = false
        chosenBrightness()
    }

    /** The lens is never black while it is worn. */
    private fun rest() {
        resting = true
        justCame = false
        changing = false
        effects += LensEffect.Brightness(1f / BRIGHTEST)
        val left = screen == Screen.TRANSLATE && talk != Talk.RUNNING || screen == Screen.STATUS || screen == Screen.SETTINGS
        if (left) screen = Screen.HOME
    }

    private fun wake() {
        if (displayOn) return
        displayOn = true
        active()
        val inUse = now - offAt <= IN_USE_MS
        if (!inUse && talk == Talk.PAUSED) stop()
        if (!welcoming && (!inUse || screen == Screen.HOME)) screen = Screen.TRANSLATE
    }

    private fun goOff() {
        if (!displayOn) return
        displayOn = false
        offAt = now
        mark = null
        justCame = false
        dropAnswer()
        if (talk == Talk.RUNNING) pause(null)
    }

    /** Null = nothing to wait for. */
    private fun restAt(): Long? = when {
        resting || answering.shown -> null
        screen == Screen.STATUS || screen == Screen.HOME && !justCame -> activeAt + GLANCE_MS
        screen == Screen.TRANSLATE && talk == Talk.READY -> activeAt + GLANCE_MS
        else -> activeAt + READ_MS
    }

    // The talk

    private fun startTalk() {
        if (link != Link.NOT_PAIRED) listen()
    }

    /** Lines begin only here: after a tap or a word to Nova, or when the wearer opened the microphone at the computer. */
    private fun listen() {
        if (talk == Talk.READY) captions.clear() else captions.seal()
        captions.newest()
        talk = Talk.RUNNING
        whyPaused = null
        engineAnswered()
        linkLostAt = now
        active()
    }

    /** A trouble is over when the engine hears somebody again, with words for the lens or without. */
    private fun engineAnswered() {
        trouble = null
        engineWaits = false
        voiceAt = now
    }

    private fun pause(why: Notice?) {
        talk = Talk.PAUSED
        whyPaused = why
        captions.silent()
        captions.newest()
        active()
    }

    private fun stop() {
        talk = Talk.READY
        whyPaused = null
        captions.clear()
    }

    private fun microphone(open: Boolean, problem: String?) {
        if (open) whyPaused = null
        when (listening.changed(open, now)) {
            MicrophoneNews.AS_ASKED -> Unit
            MicrophoneNews.OPENED_ELSEWHERE -> openedElsewhere()
            MicrophoneNews.LOST ->
                if (talk == Talk.RUNNING) pause(problem?.let { Notice("The microphone is off.", clean(it)) })
        }
    }

    private fun openedElsewhere() {
        if (!displayOn) {
            effects += LensEffect.LightUp
            wake()
        }
        screen = Screen.TRANSLATE
        listen()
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
                if (was == Link.CONNECTED && link != Link.CONNECTED) {
                    linkLostAt = now
                    answering.cut(now)
                }
                if (was != Link.CONNECTED && link == Link.CONNECTED) {
                    trouble = null
                    listening.tellAgain()
                }
            }
            is HubEvent.SoundLost -> if (talk == Talk.RUNNING) captions.gap()
            is HubEvent.Sound -> Unit
        }
    }

    private fun message(m: ToGlasses) {
        when (m) {
            is Line -> if (talk != Talk.READY) {
                captions.line(m, now)
                engineAnswered()
                if (talk == Talk.RUNNING) active()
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
            is Hears -> engineAnswered()
            is Trouble -> if (m.what == ENGINE_QUIET) engineWaits = true else troubled(clean(m.say))
            is Weather -> {
                outside = m.temp
                outsideUntil = now + WEATHER_MS
            }
            is Nova -> answer(m)
            is Do -> if (displayOn && !welcoming) toldTo(m.what)
            else -> Unit
        }
    }

    private fun troubled(why: String) {
        if (talk == Talk.RUNNING && why != trouble) active()
        trouble = why
    }

    private fun answer(m: Nova) {
        if (!displayOn || !answering.take(m, now)) return
        answering.speaking?.takeIf { it != m.id }?.let { effects += LensEffect.StopSpeaking(it) }
        // It was not meant for Nova after all, or it was an order that needs no answer.
        if (m.done && m.say.isEmpty()) answering.leave()
        active()
    }

    private fun dropAnswer() {
        answering.close()?.let { effects += LensEffect.StopSpeaking(it) }
    }

    private fun toldTo(what: String) {
        when (what) {
            "translate" -> {
                dropAnswer()
                active()
                screen = Screen.TRANSLATE
                if (talk != Talk.RUNNING) startTalk()
            }
            "stop" -> if (talk != Talk.READY) {
                active()
                stop()
            }
            "up", "down" -> repeat(SAID_STEPS) { change(Option.HEIGHT, if (what == "up") 1 else -1) }
            "bigger", "smaller" -> change(Option.SIZE, if (what == "bigger") 1 else -1)
            "brighter", "darker" -> repeat(SAID_STEPS) { change(Option.BRIGHTNESS, if (what == "brighter") 1 else -1) }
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
            effects += LensEffect.LightUp
            displayOn = true
            if (!welcoming) screen = Screen.HOME
        }
        active()
        if (screen == Screen.HOME) justCame = true
    }

    private fun seeNewest() {
        val text = newest?.takeIf { lit && screen == Screen.HOME && !answering.shown && !it.seen } ?: return
        newest = text.copy(seen = true)
        effects += LensEffect.Send(Got(text.id, "shown", now))
    }

    // Time

    private fun timePasses() {
        captions.timePasses(now)
        newest = newest?.takeIf { now < it.untilMs }
        outside = outside?.takeIf { now < outsideUntil }
        if (captions.readingOlder && now >= movedAt + READ_MS) captions.newest()
        if (answering.closeAt?.let { now >= it } == true) {
            answering.leave()
            active()
        }
        if (displayOn && restAt()?.let { now >= it } == true) rest()
    }

    /** With a dark display there is no timer at all. A tick that comes too early does no harm, so one is not moved to later. */
    private fun askForTick() {
        val next = if (displayOn) nextTimes().filter { it > now }.minOrNull() else null
        val asked = tickAt
        if (next == asked || next != null && asked != null && asked in (now + 1)..next) return
        tickAt = next
        effects += LensEffect.TickAt(next)
    }

    private fun nextTimes(): List<Long> = buildList {
        restAt()?.let(::add)
        answering.closeAt?.let(::add)
        addAll(listening.nextTimes(nameWanted))
        if (outside != null) add(outsideUntil)
        if (mark != null) add(markUntil)
        if (captions.changed) add(laidAt + TEXT_EVERY_MS)
        if (captions.readingOlder) add(movedAt + READ_MS)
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
        if (answering.shown) p.answer() else p.screen()
        if (screen != Screen.HOME || answering.shown) {
            p.top(time, outside, charge)
            if (newest?.seen == false) p.dot(Look.RIGHT - 4, 470f, 8f)
        }
        if (listening.open) p.wave()
        if (withMark && now < markUntil) mark?.let { p.heard(it) }
        return p.scene(options.lift)
    }

    private fun Page.screen() {
        when (screen) {
            Screen.HELLO -> {
                hello(link)
                foot(word(if (link == Link.CONNECTED) "" else "I keep trying"), "Tap to go on")
            }
            Screen.THREE_MOVES -> {
                threeMoves()
                foot(word("That is all"), "Tap to begin")
            }
            Screen.HOME -> {
                home(time, outside, charge, newest)
                foot(word(wordsOf(link)), if (newest == null) "" else "Tap to open")
            }
            Screen.SENT_TEXT -> opened?.let {
                sentText(it, page)
                val pages = widths.pagesOf(it).size
                if (pages > 1) pageFoot(page, pages) else foot("Double tap to close", "")
            }
            Screen.TRANSLATE -> translate()
            Screen.STATUS -> {
                status(charge, link)
                foot(word(""), "Tap for settings")
            }
            Screen.SETTINGS -> {
                settings(options, option, changing)
                foot("Swipe", if (changing) "Tap when done" else "Tap to change")
            }
        }
    }

    private fun Page.answer() {
        answering.draw(this)
        when {
            answering.asking -> foot("Thinking", "")
            answering.speaking != null -> foot("Speaking", "Tap to stop")
            answering.pages > 1 -> pageFoot(answering.page, answering.pages)
            else -> foot(word(""), if (answering.done) "Tap to close" else "")
        }
    }

    private fun Page.pageFoot(page: Int, pages: Int) = foot("Page ${page + 1} of $pages", "Tap for more")

    private fun word(usual: String) = when {
        !listening.open -> usual
        talk == Talk.RUNNING && trouble == null && engineWaits -> "Waiting"
        talk == Talk.RUNNING && noticeNow() == null -> "Translating"
        talk != Talk.RUNNING && nameWanted -> if (trouble == null) "Say \"Nova\"" else "No Nova"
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
        if (talk == Talk.PAUSED) foot("Paused", "Tap to go on", act = true) else foot(word("Starting"), "Tap to pause")
    }

    private fun noticeNow(): Notice? = when {
        talk == Talk.PAUSED -> whyPaused
        trouble != null -> Notice("No translation now.", trouble.orEmpty())
        link != Link.CONNECTED -> noticeOf(link).takeIf { now >= linkLostAt + LINK_LOST_MS }
        captions.empty && engineWaits -> Notice("Waiting for a voice.", "The words come when somebody speaks.")
        captions.empty && listening.open && now >= voiceAt + NOBODY_MS -> Notice("I hear nobody.", "Go a little closer to the voice.")
        else -> null
    }

    /** Your move was heard, and there is nothing to change. */
    private fun Page.heard(move: Move) = when (move) {
        Move.FORWARD -> stroke(462.5f to 482f, 462.5f to 496f, width = 3f)
        Move.BACK -> stroke(17.5f to 482f, 17.5f to 496f, width = 3f)
        else -> stroke(436f to 507f, 455f to 507f, width = 3f)
    }
}
