package io.github.dagas19.glasses

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import io.github.dagas19.glasses.core.direction.PlaceFinder
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.lens.Move
import io.github.dagas19.glasses.core.lens.NovaLens
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.HubLine
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Hello
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.core.wire.Saving
import io.github.dagas19.glasses.mic.Ear
import io.github.dagas19.glasses.mic.EarOut
import io.github.dagas19.glasses.mic.PhoneRecorder
import io.github.dagas19.glasses.mic.Together
import io.github.dagas19.glasses.net.line.PairedHub
import io.github.dagas19.glasses.net.line.PinnedHubLine
import io.github.dagas19.glasses.power.BatteryWatch
import io.github.dagas19.glasses.power.Hold
import io.github.dagas19.glasses.power.PhoneLocks
import io.github.dagas19.glasses.power.Power
import io.github.dagas19.glasses.power.PowerLog
import io.github.dagas19.glasses.power.later
import io.github.dagas19.glasses.speaker.PhoneSpeaker
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The window of the activity. */
interface LensWindow {
    fun draw(scene: Scene)

    /** [level] from 0 to 1, below 0 = as the system has it. */
    fun brightness(level: Float)

    fun askForMicrophone()
}

/** One for the whole app: puts the parts together and is the [Body] of the [Shell]. Main thread only. */
class Glasses(private val context: Context, private val crash: CrashNote) : Body {
    private val main = Handler(Looper.getMainLooper())
    private val clock = SystemClock::elapsedRealtime
    val letters = Letters(context.assets)
    private val kept = context.getSharedPreferences("lens", Context.MODE_PRIVATE)

    private val power = Power(main.later(), clock, PhoneLocks(context)::lockFor)
    private val battery = BatteryWatch(context, battery = { shell.on(it) }, severe = { shell.severe(it) })
    private val wifi = WifiSwitch(context, main) { shell.network(it) }
    private val worn = WornWatch(context, worn = { shell.on(LensEvent.Worn(it, clock())) }, log = { shell.log("worn", it) })
    private val speaker = PhoneSpeaker { number -> main.post { shell.played(number) } }

    /**
     * Where the four microphones sit is not measured yet, and no arrow is better than a wrong one.
     * Until then this is null and the engine alone tells the people apart.
     */
    private val finder: PlaceFinder? = null

    /** When the finder is too slow the oldest work goes: a late arrow is worth nothing. */
    private val places = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(PLACES_WAITING), ThreadPoolExecutor.DiscardOldestPolicy(),
    )
    private val head = HeadSensor(context, main) { yaw, atMs -> places.execute { finder?.head(yaw, atMs) } }

    private val together = Together { pcm, atMs -> line?.sound(pcm, atMs) }

    private val earOut = object : EarOut {
        override fun sound(pcm: ShortArray, atMs: Long) {
            if (shell.ownVoice.covers(atMs)) together.flush() else together.add(pcm, atMs)
        }

        override fun raw(raw: Array<ShortArray>, atMs: Long) {
            val finder = finder ?: return
            places.execute {
                finder.sound(raw, atMs)
                val tags = finder.take()
                if (tags.isNotEmpty()) main.post { shell.heard(tags) }
            }
        }

        override fun quiet(q: Quiet) {
            together.flush()
            if (!shell.ownVoice.covers(clock())) main.post { shell.send(q) }
        }

        override fun sending(on: Boolean) {
            if (!on) together.flush()
            main.post { shell.sending(on) }
        }

        override fun microphone(open: Boolean, trouble: String?) {
            together.flush()
            main.post { shell.on(LensEvent.Microphone(open, trouble, clock())) }
        }

        override fun log(data: JsonObject) {
            main.post { shell.log("mic", data) }
        }
    }
    private val ear = Ear(
        PhoneRecorder::open,
        Executors.newSingleThreadExecutor {
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                it.run()
            }, "ear")
        },
        clock,
        earOut,
    )

    /** Read by the ear's thread. */
    @Volatile
    private var line: HubLine? = null
    private var window: LensWindow? = null
    private var brightness = -1f
    private var asking = false

    /** The lens asks for the microphone by itself. The system's question comes back only after a tap. */
    private var refused = false

    private val shell: Shell = Shell(
        NovaLens(letters), this, speaker, power, PowerLog(power, main.later(), clock, battery::counters) { shell.log("power", it) },
        main.later(), clock,
    ) { out ->
        builtInPairing()?.let { pairing ->
            lineTo(pairing) { event ->
                main.post {
                    out(event)
                    if (event == HubEvent.LinkChanged(Link.CONNECTED)) tellCrash()
                }
            }
        }.also { line = it }
    }

    init {
        shell.start(kept.all.mapValues { it.value.toString() })
        battery.start()
        worn.start()
        shell.log("start", buildJsonObject {
            put("app", BuildConfig.VERSION_NAME)
            put("model", Build.MODEL)
            put("system", Build.DISPLAY)
            put("current_ua", battery.counters().currentUa)
            put("display_timeout_ms", Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, -1))
        })
    }

    /** The note is gone once it is taken, so it waits until the hub is there. */
    private fun tellCrash() {
        crash.take()?.let { shell.log("crash", buildJsonObject { put("text", it) }) }
    }

    private fun lineTo(pairing: Pairing, out: (HubEvent) -> Unit): HubLine = PinnedHubLine(
        PairedHub(pairing.addresses, pairing.port, pairing.hubKeySha256),
        Hello(
            v = listOf(1, 1),
            id = pairing.id,
            key = pairing.key,
            app = BuildConfig.VERSION_NAME,
            can = listOf("pcm16", "places", "text"),
            lens = listOf(Scene.WIDTH, Scene.HEIGHT),
        ),
        clock,
        out = out,
    )

    // From the activity

    fun shown(on: LensWindow) {
        window = on
        on.brightness(brightness)
        on.draw(shell.shown)
        shell.on(LensEvent.Display(true, clock()))
    }

    /** The display went dark or another app came in front. */
    fun hidden(from: LensWindow) {
        if (window != from) return
        window = null
        shell.on(LensEvent.Display(false, clock()))
    }

    fun moved(move: Move) {
        if (move == Move.TAP) refused = false
        shell.on(LensEvent.Moved(move, clock()))
    }

    fun time(text: String) = shell.on(LensEvent.TimeOfDay(text, clock()))

    fun microphoneAnswer(allowed: Boolean) {
        val wanted = asking
        asking = false
        refused = !allowed
        if (allowed && wanted) ear.open()
        if (allowed && !wanted) shell.on(LensEvent.Microphone(open = false, null, clock()))
        if (!allowed) shell.on(LensEvent.Microphone(open = false, NOT_ALLOWED, clock()))
    }

    // Body

    override fun draw(scene: Scene) {
        window?.draw(scene)
    }

    /** It brings the activity back, and that sends the event. */
    override fun lightUp() {
        if (!context.getSystemService(PowerManager::class.java).isInteractive) power.take(Hold.LIGHT_UP)
        if (window != null) shell.on(LensEvent.Display(true, clock()))
    }

    override fun brightness(level: Float) {
        brightness = level
        window?.brightness(level)
    }

    override fun microphone(open: Boolean) {
        val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        asking = open && !allowed
        when {
            !open -> ear.close()
            allowed -> ear.open()
            refused -> microphoneAnswer(false)
            else -> window?.askForMicrophone() ?: microphoneAnswer(false)
        }
    }

    override fun closeWhenQuiet(on: Boolean) {
        ear.closeWhenQuiet = on
    }

    override fun headSensor(on: Boolean) = head.set(on && finder != null)

    override fun saving(how: Saving) {
        together.pieces = how.together
        ear.firstWay = how.mic
    }

    override fun save(name: String, value: String) = kept.edit().putString(name, value).apply()

    override fun wifiOn() = wifi.on()

    private companion object {
        const val NOT_ALLOWED = "The microphone is not allowed. Tap to be asked again."

        /** About one second of sound and head turns. */
        const val PLACES_WAITING = 64
    }
}
