package io.github.dagas19.glasses.hub.browser

import io.github.dagas19.glasses.core.lens.FontWidths
import io.github.dagas19.glasses.core.lens.Lens
import io.github.dagas19.glasses.core.lens.LensEffect
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.hub.LensLink
import io.github.dagas19.glasses.hub.LensLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The value of [Listen.mic] when the captions come from the computer's microphone. */
const val COMPUTER = "computer"

/** The value of [Listen.mic] when a saved talk is wanted instead of a microphone. */
const val SAMPLE = "sample"

/**
 * Does for one open page what the glasses app does for the glasses: runs the [Lens] and carries out its effects.
 * All work goes through [inbox], one piece after the other, so nothing here needs a lock.
 */
internal class BrowserLens(
    override val id: String,
    private val lens: Lens,
    private val links: LensLinks,
    private val settings: BrowserSettings,
    private val microphoneMissing: String?,
    private val toPage: suspend (ToPage) -> Unit,
) : LensLink {
    override val local = true

    private val clock = settings.clock
    private val inbox = Channel<suspend CoroutineScope.() -> Unit>(Channel.UNLIMITED)
    private var shown: Scene? = null
    private var tickAt: Long? = null
    private var tick: Job? = null

    /** Where the sound comes from. For the lens a saved talk is a microphone like any other. */
    private var source = COMPUTER
    private var open = false
    private var listening = false
    private var pageToHubMs: Long? = null
    private var replaced = false

    /** The number of the answer whose sound comes now, and of the last one that was over. */
    private var speaking: Int? = null
    private var over: Int? = null

    override fun send(m: ToGlasses) = later {
        if (m is Bye) replaced = true else tell(LensEvent.FromHub(HubEvent.Message(m), clock()))
    }

    /** The page does not play it. Its end is told, so that the hub goes on as with real glasses. */
    override fun sound(number: Int, pcm: ShortArray) = later {
        if (number == over) return@later
        if (number != speaking) {
            speaking?.let { endAnswer(it, "stopped") }
            speaking = number
            tell(LensEvent.Speaking(number, true, clock()))
        }
        if (pcm.isEmpty()) endAnswer(number, "spoken")
    }

    fun fromPage(m: FromPage) = later {
        when (m) {
            // Was read before this lens was made.
            is FromPage.Start -> Unit
            is FromPage.Moved -> tell(LensEvent.Moved(m.move, clock()))
            is FromPage.Microphone -> computerMicrophone(m)
            is FromPage.Quiet -> pageToHubMs?.let { links.message(this@BrowserLens, Quiet(m.at + it, m.ms)) }
            is FromPage.Sample -> sample(m.play)
        }
    }

    fun sound(frame: Frame) = later {
        if (source != COMPUTER || !open) return@later
        val shift = pageToHubMs ?: (clock() - PIECE_MS - frame.atMs).also { pageToHubMs = it }
        links.sound(this@BrowserLens, frame.pcm(), frame.atMs + shift)
    }

    /** Returns when a newer page took the place of this one. */
    suspend fun run(saved: Map<String, String>) = coroutineScope {
        toPage(ToPage.About(microphoneMissing))
        tell(LensEvent.Started(saved, clock()))
        tell(LensEvent.Display(true, clock()))
        tell(LensEvent.FromHub(HubEvent.LinkChanged(Link.CONNECTED), clock()))
        launch { tellTimeOfDay() }
        links.came(this@BrowserLens)
        // This lens starts without a talk, but the page may have been loaded again in the middle of one.
        links.message(this@BrowserLens, Listen(on = false))
        try {
            while (!replaced) inbox.receive()()
            toPage(ToPage.Replaced)
        } finally {
            links.gone(this@BrowserLens)
        }
        coroutineContext.cancelChildren()
    }

    private fun later(work: suspend CoroutineScope.() -> Unit) {
        inbox.trySend(work)
    }

    private suspend fun CoroutineScope.tell(e: LensEvent) {
        lens.on(e).forEach { carryOut(it) }
        val scene = lens.scene()
        if (scene == shown) return
        shown = scene
        toPage(ToPage.Picture(scene, scene.texts.map { settings.widths.width(it.text, it.size) }))
    }

    private suspend fun CoroutineScope.carryOut(effect: LensEffect) {
        when (effect) {
            is LensEffect.Send -> say(effect.message)
            is LensEffect.Microphone -> switchMicrophone(effect.open)
            // The page is never dark.
            is LensEffect.LightUp -> Unit
            is LensEffect.StopSpeaking -> later { endAnswer(effect.id, "stopped") }
            is LensEffect.Brightness -> toPage(ToPage.Brightness(effect.level))
            is LensEffect.Save -> toPage(ToPage.Save(effect.name, effect.value))
            is LensEffect.TickAt -> planTick(effect.atMs)
        }
    }

    private suspend fun CoroutineScope.endAnswer(number: Int, how: String) {
        if (number == over) return
        over = number
        if (number == speaking) speaking = null
        links.message(this@BrowserLens, Got("nova-$number", how, clock()))
        tell(LensEvent.Speaking(number, false, clock()))
    }

    private suspend fun say(m: ToHub) {
        // Nobody says "Nova" in a saved talk, so it ends together with its captions.
        if (m is Listen && m.on && !m.captions && source == SAMPLE) return later {
            opened(false)
            source = COMPUTER
        }
        if (m is Listen) {
            listening = m.on
            toPage(ToPage.Sample(m.on && source == SAMPLE))
        }
        links.message(this, if (m is Listen && m.on) m.copy(mic = source) else m)
    }

    private suspend fun switchMicrophone(wanted: Boolean) = when {
        source == SAMPLE -> later { opened(wanted) }
        wanted && microphoneMissing != null -> later { opened(false, microphoneMissing) }
        else -> toPage(ToPage.Microphone(wanted))
    }

    private suspend fun CoroutineScope.computerMicrophone(m: FromPage.Microphone) {
        if (source == SAMPLE) {
            if (!m.open) return
            opened(false)
            source = COMPUTER
        }
        if (m.open) pageToHubMs = null
        opened(m.open, m.trouble)
    }

    private suspend fun CoroutineScope.sample(play: Boolean) {
        if (play == (source == SAMPLE && open)) return
        opened(false)
        source = if (play) SAMPLE else COMPUTER
        if (play) opened(true)
    }

    /** The buttons under the lens start and stop a talk too, so the hub hears of it even when the lens says nothing. */
    private suspend fun CoroutineScope.opened(now: Boolean, trouble: String? = null) {
        if (now == open && trouble == null) return
        open = now
        tell(LensEvent.Microphone(now, trouble, clock()))
        if (listening != now) say(if (now) settings.talk else Listen(on = false))
    }

    private fun CoroutineScope.planTick(atMs: Long?) {
        tick?.cancel()
        tickAt = atMs
        if (atMs != null) tick = launch {
            delay(atMs - clock())
            later {
                if (tickAt != atMs) return@later
                tickAt = null
                tell(LensEvent.Tick(clock()))
            }
        }
    }

    private suspend fun tellTimeOfDay() {
        while (true) {
            val now = LocalTime.now()
            later { tell(LensEvent.TimeOfDay(now.format(hoursAndMinutes), clock())) }
            delay(MINUTE_MS - now.toNanoOfDay() / 1_000_000 % MINUTE_MS)
        }
    }

    private companion object {
        const val PIECE_MS = 40
        const val MINUTE_MS = 60_000L
        val hoursAndMinutes: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
