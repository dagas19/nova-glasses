package io.github.dagas19.glasses

import io.github.dagas19.glasses.core.direction.PlaceTag
import io.github.dagas19.glasses.core.lens.Lens
import io.github.dagas19.glasses.core.lens.LensEffect
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.lens.Move
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.HubLine
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.core.wire.ToHub
import io.github.dagas19.glasses.power.Heat
import io.github.dagas19.glasses.power.Hold
import io.github.dagas19.glasses.power.Later
import io.github.dagas19.glasses.power.Power
import io.github.dagas19.glasses.power.PowerLog
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the glasses can do. No call waits. */
interface Body {
    fun draw(scene: Scene)

    /** Comes back as [LensEvent.Display] when it is so. */
    fun display(on: Boolean)

    fun brightness(level: Float)

    /** Comes back as [LensEvent.Microphone] when it is so. */
    fun microphone(open: Boolean)

    fun headSensor(on: Boolean)

    fun save(name: String, value: String)

    fun wifiOn()
}

/** Joins the lens, the line and the body. All calls come from one thread. */
class Shell(
    private val lens: Lens,
    private val body: Body,
    private val power: Power,
    private val powerLog: PowerLog,
    private val later: Later,
    private val clock: () -> Long,
    connect: (out: (HubEvent) -> Unit) -> HubLine?,
) {
    private val waiting = ArrayDeque<LensEvent>()
    private var busy = false
    private var stopTick: () -> Unit = {}

    private var displayOn = false
    private var listening = false
    private var battery: LensEvent.Battery? = null
    private var severe = false
    private var heat = Heat.FINE
    private var sentState: State? = null

    private var network = false
    private var lineLink = Link.SEARCHING
    private var shownLink: Link? = null

    var shown = Scene()
        private set

    private val line = connect(::fromHub)

    fun start(saved: Map<String, String>) {
        on(LensEvent.Started(saved, clock()))
        body.wifiOn()
        tellLink()
    }

    /** An event that comes while another one is carried out waits for its turn. */
    fun on(e: LensEvent) {
        waiting += e
        if (busy) return
        busy = true
        try {
            while (waiting.isNotEmpty()) take(waiting.removeFirst())
        } finally {
            busy = false
        }
        val scene = lens.scene()
        if (scene != shown) {
            shown = scene
            body.draw(scene)
        }
    }

    fun network(there: Boolean) {
        if (there == network) return
        network = there
        if (there) line?.retryNow()
        tellLink()
    }

    /** The system says that the glasses are far too hot, whatever the battery sensor says. */
    fun severe(now: Boolean) {
        severe = now
        checkHeat()
    }

    fun heard(tags: List<PlaceTag>) = tags.forEach {
        send(it.place)
        on(LensEvent.Heard(it, clock()))
    }

    fun send(m: ToHub) {
        line?.send(m)
    }

    fun log(what: String, data: JsonObject) = send(Log(clock(), what, data))

    private fun fromHub(e: HubEvent) {
        if (e is HubEvent.LinkChanged) {
            lineLink = e.link
            tellLink()
        } else {
            on(LensEvent.FromHub(e, clock()))
        }
    }

    private fun tellLink() {
        val link = when {
            line == null -> Link.NOT_PAIRED
            !network -> Link.NO_WIFI
            else -> lineLink
        }
        if (link == shownLink) return
        shownLink = link
        on(LensEvent.FromHub(HubEvent.LinkChanged(link), clock()))
    }

    private fun take(e: LensEvent) {
        if (e is LensEvent.Display && e.on == displayOn) return
        when (e) {
            is LensEvent.Display -> displayChanged(e.on)
            is LensEvent.Microphone -> microphoneChanged(e.open)
            is LensEvent.Battery -> battery = e
            is LensEvent.Moved -> if (e.move == Move.TAP) retryLine()
            else -> Unit
        }
        val told = if (e is LensEvent.Microphone && !e.open && e.trouble == null && heat == Heat.STOP) {
            e.copy(trouble = TOO_HOT)
        } else {
            e
        }
        lens.on(told).forEach(::carryOut)
        if (e is LensEvent.Battery) checkHeat()
        tellState()
    }

    private fun carryOut(effect: LensEffect) {
        when (effect) {
            is LensEffect.Send -> send(effect.message)
            is LensEffect.Microphone -> if (effect.open) openMicrophone() else body.microphone(false)
            is LensEffect.Display -> body.display(effect.on)
            is LensEffect.Brightness -> body.brightness(effect.level)
            is LensEffect.Save -> body.save(effect.name, effect.value)
            is LensEffect.TickAt -> tickAt(effect.atMs)
        }
    }

    private fun openMicrophone() {
        if (heat == Heat.STOP) {
            on(LensEvent.Microphone(open = false, trouble = TOO_HOT, clock()))
            return
        }
        body.wifiOn()
        body.microphone(true)
    }

    private fun tickAt(atMs: Long?) {
        stopTick()
        stopTick = if (atMs == null) {
            {}
        } else {
            later.after((atMs - clock()).coerceAtLeast(0)) { on(LensEvent.Tick(clock())) }
        }
    }

    private fun displayChanged(on: Boolean) {
        displayOn = on
        if (on) {
            body.wifiOn()
            retryLine()
        } else {
            body.microphone(false)
        }
    }

    private fun microphoneChanged(open: Boolean) {
        listening = open
        if (open) power.take(Hold.CAPTIONS) else power.drop(Hold.CAPTIONS)
        body.headSensor(open)
    }

    private fun retryLine() {
        if (network && lineLink != Link.CONNECTED) line?.retryNow()
    }

    private fun checkHeat() {
        val now = Heat.of(battery?.temp, severe)
        if (now == heat) return
        heat = now
        log("heat", buildJsonObject {
            put("limit", now.name.lowercase())
            put("temp", battery?.temp)
            put("severe", severe)
        })
        if (now == Heat.STOP) body.microphone(false)
    }

    /** Small steps of the temperature are not worth waking the radio. */
    private fun tellState() {
        val b = battery ?: return
        powerLog.now(displayOn, listening, b)
        val state = State(displayOn, b.percent, b.temp, b.charging)
        if (sentState?.copy(temp = 0f) == state.copy(temp = 0f) && sentState?.temp?.toInt() == b.temp.toInt()) return
        sentState = state
        send(state)
    }

    companion object {
        const val TOO_HOT = "The glasses are too hot. Let them cool down."
    }
}
