package io.github.dagas19.glasses

import io.github.dagas19.glasses.core.direction.PlaceTag
import io.github.dagas19.glasses.core.fake.FakeLens
import io.github.dagas19.glasses.core.fake.FakeLine
import io.github.dagas19.glasses.core.fake.FixedClock
import io.github.dagas19.glasses.core.lens.LensEffect
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.lens.Move
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.State
import io.github.dagas19.glasses.power.Counters
import io.github.dagas19.glasses.power.Power
import io.github.dagas19.glasses.power.PowerLog
import io.github.dagas19.glasses.power.SystemLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTest {
    private val clock = FixedClock(1_000)
    private val later = FakeLater(clock)
    private val lens = FakeLens()
    private val body = FakeBody()
    private var locksHeld = 0
    private val power = Power(later, clock) {
        object : SystemLock {
            override fun take() {
                locksHeld++
            }

            override fun release() {
                locksHeld--
            }
        }
    }
    private lateinit var line: FakeLine
    private val shell: Shell = shell(paired = true)

    private fun shell(paired: Boolean): Shell {
        lateinit var made: Shell
        val log = PowerLog(power, clock, { Counters(100_000, 0, 0) }) { made.log("power", it) }
        made = Shell(lens, body, power, log, later, clock) { out ->
            line = FakeLine(out)
            if (paired) line else null
        }
        return made
    }

    private fun effect(vararg effects: LensEffect) {
        lens.nextEffects = effects.toList()
        shell.on(LensEvent.Moved(Move.FORWARD, clock.now))
    }

    private fun display(on: Boolean) = shell.on(LensEvent.Display(on, clock.now))

    /** As the real microphone does: it opens or closes only when asked, and tells it. */
    private fun microphoneFollows() = shell.on(LensEvent.Microphone(body.microphoneWanted, null, clock.now))

    private fun startListening() {
        display(true)
        effect(LensEffect.Microphone(true))
        microphoneFollows()
    }

    private fun battery(temp: Float) = shell.on(LensEvent.Battery(80, temp, false, clock.now))

    private fun links() = lens.events.filterIsInstance<LensEvent.FromHub>()
        .mapNotNull { (it.event as? HubEvent.LinkChanged)?.link }

    private fun logs(what: String) = line.sent.filterIsInstance<Log>().filter { it.what == what }.map { it.data }

    @Test
    fun `every effect is carried out`() {
        val message = Listen(on = true, from = listOf("tl"), to = "en")
        effect(
            LensEffect.Send(message), LensEffect.Display(false), LensEffect.Brightness(0.4f),
            LensEffect.Save("size", "28"), LensEffect.Microphone(true),
        )
        assertEquals(listOf(message), line.sent)
        assertEquals(listOf("display false", "brightness 0.4", "save size=28", "wifi"), body.calls)
        assertTrue(body.microphoneWanted)

        effect(LensEffect.Microphone(false))
        assertFalse(body.microphoneWanted)
    }

    @Test
    fun `a tick comes at its time, and a new one takes the place of the old one`() {
        effect(LensEffect.TickAt(6_000))
        effect(LensEffect.TickAt(9_000))
        later.pass(7_999)
        assertTrue(lens.events.none { it is LensEvent.Tick })
        later.pass(1)
        assertEquals(LensEvent.Tick(9_000), lens.events.last())

        effect(LensEffect.TickAt(20_000), LensEffect.TickAt(null))
        assertTrue(later.waiting.isEmpty())
    }

    @Test
    fun `B4 an equal picture is not drawn again`() {
        lens.shown = Scene(texts = listOf(Scene.Text(16f, 300f, 28f, "one")))
        effect()
        effect()
        assertEquals(listOf(lens.shown), body.drawn)
    }

    @Test
    fun `B1 the microphone is open only while listening`() {
        startListening()
        assertTrue(body.microphoneWanted)

        effect(LensEffect.Microphone(false))
        assertFalse("paused or stopped", body.microphoneWanted)
        microphoneFollows()

        startListening()
        display(false)
        assertFalse("lens off, although the lens did not ask", body.microphoneWanted)
    }

    @Test
    fun `B2 no lock is held at rest`() {
        shell.start(emptyMap())
        assertEquals(0, locksHeld)
        startListening()
        assertEquals(1, locksHeld)
        assertTrue(body.headOn)

        effect(LensEffect.Microphone(false))
        microphoneFollows()
        assertEquals(0, locksHeld)
        assertFalse(body.headOn)

        startListening()
        display(false)
        microphoneFollows()
        assertEquals(0, locksHeld)
    }

    @Test
    fun `B6 the shell runs no timer at rest`() {
        shell.start(emptyMap())
        shell.network(true)
        battery(30f)
        startListening()
        display(false)
        microphoneFollows()
        assertTrue(later.waiting.isEmpty())

        val sent = line.sent.size
        later.pass(3_600_000)
        assertEquals(sent, line.sent.size)
    }

    @Test
    fun `B9 at 42 degrees captions go on as text only`() {
        startListening()
        battery(42f)
        assertTrue(body.microphoneWanted)
        assertEquals("\"text_only\"", logs("heat").single()["limit"].toString())
    }

    @Test
    fun `B9 at 45 degrees the microphone closes and the lens hears why`() {
        startListening()
        battery(45f)
        assertFalse(body.microphoneWanted)
        microphoneFollows()
        assertEquals(LensEvent.Microphone(false, Shell.TOO_HOT, clock.now), lens.events.last())

        effect(LensEffect.Microphone(true))
        assertFalse("not again while it is too hot", body.microphoneWanted)
        assertEquals(LensEvent.Microphone(false, Shell.TOO_HOT, clock.now), lens.events.last())

        battery(41.9f)
        effect(LensEffect.Microphone(true))
        assertTrue(body.microphoneWanted)
    }

    @Test
    fun `B9 the alarm of the system stops too, whatever the battery says`() {
        startListening()
        battery(33f)
        shell.severe(true)
        assertFalse(body.microphoneWanted)
        shell.severe(false)
        effect(LensEffect.Microphone(true))
        assertTrue(body.microphoneWanted)
    }

    @Test
    fun `without pairing values the lens says so, also without Wi-Fi`() {
        lens.events.clear()
        shell(paired = false).start(mapOf("size" to "28"))
        assertEquals(LensEvent.Started(mapOf("size" to "28"), clock.now), lens.events.first())
        assertEquals(listOf(Link.NOT_PAIRED), links())
    }

    @Test
    fun `Wi-Fi is switched on at the start, with the lens and before a session, then the network event counts`() {
        shell.start(emptyMap())
        assertEquals(listOf("wifi"), body.calls)
        assertEquals(listOf(Link.NO_WIFI), links())
        assertEquals(0, line.retries)

        shell.network(true)
        assertEquals(1, line.retries)
        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        shell.network(false)
        line.receive(HubEvent.LinkChanged(Link.SEARCHING))
        assertEquals(listOf(Link.NO_WIFI, Link.SEARCHING, Link.CONNECTED, Link.NO_WIFI), links())

        display(true)
        effect(LensEffect.Microphone(true))
        assertEquals(listOf("wifi", "wifi", "wifi"), body.calls)
    }

    @Test
    fun `a connection that lives through a short loss of Wi-Fi is shown as there again`() {
        shell.network(true)
        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        shell.network(false)
        shell.network(true)
        assertEquals(listOf(Link.CONNECTED, Link.NO_WIFI, Link.CONNECTED), links().takeLast(3))
    }

    @Test
    fun `a tap and the display try the line at once, but not when it is there`() {
        shell.network(true)
        display(true)
        shell.on(LensEvent.Moved(Move.TAP, clock.now))
        assertEquals(3, line.retries)
        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        shell.on(LensEvent.Moved(Move.TAP, clock.now))
        assertEquals(3, line.retries)
    }

    @Test
    fun `a place goes to the hub and to the lens`() {
        val tag = PlaceTag(Place(0, 100, 1, mapOf(1 to 0.9f), own = false), turn = -40f)
        shell.heard(listOf(tag))
        assertEquals(listOf(tag.place), line.sent)
        assertEquals(listOf(LensEvent.Heard(tag, clock.now)), lens.events)
    }

    @Test
    fun `the hub hears about the state only when it matters`() {
        display(true)
        battery(34.1f)
        battery(34.8f)
        battery(35.0f)
        display(false)
        val states = line.sent.filterIsInstance<State>()
        assertEquals(listOf(34.1f, 35.0f, 35.0f), states.map { it.temp })
        assertEquals(listOf(true, true, false), states.map { it.display })
    }

    @Test
    fun `each state leaves one row with what it cost`() {
        display(true)
        battery(30f)
        later.pass(5_000)
        startListening()
        later.pass(60_000)
        effect(LensEffect.Microphone(false))
        microphoneFollows()

        val (lit, listening) = logs("power")
        assertEquals("5000", lit["display_ms"].toString())
        assertEquals("0", lit["mic_ms"].toString())
        assertEquals("60000", listening["mic_ms"].toString())
        assertEquals("60000", listening["wifi_lock_ms"].toString())
        assertEquals("100000", listening["uah_to"].toString())
    }
}
