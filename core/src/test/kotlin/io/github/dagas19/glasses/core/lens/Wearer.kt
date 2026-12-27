package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.direction.PlaceTag
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Card
import io.github.dagas19.glasses.core.wire.Line
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Nova
import io.github.dagas19.glasses.core.wire.Person
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Put
import io.github.dagas19.glasses.core.wire.ToGlasses
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.core.wire.Weather
import io.github.dagas19.glasses.core.wire.Who

val welcomed = mapOf("welcomed" to "yes")
val withoutNova = welcomed + ("nova" to "off")

/** The height at which everything stands where [Look] says. */
private val straight = mapOf("height" to "4")

/** Glasses without glasses: carries out what the lens wants, with a display, a microphone and a clock of its own. */
class Wearer(saved: Map<String, String> = welcomed, link: Link = Link.CONNECTED) {
    val lens = NovaLens(letters)
    val sent = mutableListOf<ToHub>()
    val saves = mutableListOf<LensEffect.Save>()
    val brightness = mutableListOf<Float>()
    val stopped = mutableListOf<Int>()

    /** Every picture that was drawn, and when. */
    val scenes = mutableListOf<Pair<Long, Scene>>()
    var now = 100_000L
        private set
    var displayOn = true
        private set
    var microphoneOpen = false
        private set
    var microphoneOpened = 0
        private set
    var tickAt: Long? = null
        private set

    /** When set, the microphone does not open and says this. */
    var microphoneTrouble: String? = null

    val scene get() = lens.scene()
    val words get() = scene.texts.joinToString(" | ") { it.text }

    /** Only the home screen has a big clock. */
    val atHome get() = scene.texts.any { it.text == "10:24" && it.size == Look.BIG }

    /** As dark as it can still be read. */
    val dim get() = displayOn && brightness.last() == 1f / 15
    val listens get() = sent.filterIsInstance<Listen>()

    init {
        tell(LensEvent.Started(straight + saved, now))
        tell(LensEvent.Display(true, now))
        link(link)
        tell(LensEvent.TimeOfDay("10:24", now))
        tell(LensEvent.Battery(64, 34f, false, now))
        hub(Weather(24))
    }

    fun tell(e: LensEvent) {
        val answers = mutableListOf<LensEvent>()
        for (effect in lens.on(e)) {
            when (effect) {
                is LensEffect.Send -> sent += effect.message
                is LensEffect.Save -> saves += effect
                is LensEffect.Brightness -> brightness += effect.level
                is LensEffect.TickAt -> tickAt = effect.atMs
                is LensEffect.LightUp -> {
                    displayOn = true
                    answers += LensEvent.Display(true, now)
                }
                is LensEffect.StopSpeaking -> {
                    stopped += effect.id
                    answers += LensEvent.Speaking(effect.id, false, now)
                }
                is LensEffect.Microphone -> {
                    if (effect.open) microphoneOpened++
                    microphoneOpen = effect.open && microphoneTrouble == null
                    answers += LensEvent.Microphone(microphoneOpen, microphoneTrouble, now)
                }
            }
        }
        if (scenes.lastOrNull()?.second != scene) scenes += now to scene
        answers.forEach(::tell)
    }

    fun after(ms: Long) {
        val end = now + ms
        while (true) {
            val at = tickAt?.takeIf { it <= end } ?: break
            check(at >= now) { "a tick in the past" }
            now = at
            tickAt = null
            tell(LensEvent.Tick(now))
        }
        now = end
    }

    fun does(vararg moves: Move) = moves.forEach { tell(LensEvent.Moved(it, now)) }

    /** The system does it: the button, a fold, or the glasses taken off. */
    fun display(on: Boolean) {
        displayOn = on
        tell(LensEvent.Display(on, now))
    }

    fun nova(id: Int, say: String, done: Boolean = false, ask: String = "What time is it in Tokyo?") = hub(Nova(id, ask, say, done))

    fun speaking(id: Int, on: Boolean) = tell(LensEvent.Speaking(id, on, now))

    fun hub(m: ToGlasses) = tell(LensEvent.FromHub(HubEvent.Message(m), now))

    fun link(l: Link) = tell(LensEvent.FromHub(HubEvent.LinkChanged(l), now))

    fun people(vararg labels: String) =
        hub(Who(labels.mapIndexed { i, label -> Person(i + 1, label, place = i + 1, sure = true) }))

    fun line(id: Int, who: Int?, src: String, dst: String, open: Boolean = true) = hub(Line(id, who, src, dst, now, open))

    fun hears(place: Int?, turn: Float? = null) =
        tell(LensEvent.Heard(PlaceTag(Place(now, 100, place, emptyMap(), own = false), turn), now))

    fun card(text: String, id: String = "card-1", title: String? = null, kind: String = "text", ttl: Int = 3600) =
        hub(Put(Card(id, kind, title, text, "normal", ttl)))

    fun loseSound() = tell(LensEvent.FromHub(HubEvent.SoundLost(now - 500, now), now))

    fun microphoneCloses(trouble: String) {
        microphoneOpen = false
        tell(LensEvent.Microphone(false, trouble, now))
    }

    fun starts() = does(Move.FORWARD, Move.TAP)
}

fun Scene.has(words: String) = texts.any { words in it.text }

/** The wave is the only line with so many points. */
val Scene.wave get() = strokes.find { it.points.size > 20 }
val Scene.waves get() = wave != null
