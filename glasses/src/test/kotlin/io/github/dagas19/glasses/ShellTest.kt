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
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Log
import io.github.dagas19.glasses.core.wire.Place
import io.github.dagas19.glasses.core.wire.Saving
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
    private val speaker = FakeSpeaker()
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
    private val currents = ArrayDeque<Int>()
    private lateinit var line: FakeLine
    private val shell: Shell = shell(paired = true)

    private fun shell(paired: Boolean): Shell {
        lateinit var made: Shell
        val log = PowerLog(power, later, clock, { Counters(100_000, currents.removeFirstOrNull(), 0, 0) }) { made.log("power", it) }
        made = Shell(lens, body, speaker, power, log, later, clock) { out ->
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

    private fun saveBy(how: Saving) = line.receive(HubEvent.Message(how))

    private fun links() = lens.events.filterIsInstance<LensEvent.FromHub>()
        .mapNotNull { (it.event as? HubEvent.LinkChanged)?.link }

    private fun logs(what: String) = line.sent.filterIsInstance<Log>().filter { it.what == what }.map { it.data }

    @Test
    fun `every effect is carried out`() {
        val message = Listen(on = true, from = listOf("tl"), to = "en")
        effect(
            LensEffect.Send(message), LensEffect.LightUp, LensEffect.Brightness(0.4f),
            LensEffect.Save("size", "28"), LensEffect.Microphone(true),
        )
        assertEquals(listOf(message), line.sent)
        assertEquals(listOf("close when quiet true", "light up", "brightness 0.4", "save size=28", "wifi"), body.calls)
        assertTrue(body.microphoneWanted)

        effect(LensEffect.Microphone(false))
        assertFalse(body.microphoneWanted)
    }

    private fun sound(number: Int, size: Int) = line.receive(HubEvent.Sound(number, ShortArray(size)))

    private fun spoken() = line.sent.filterIsInstance<Got>().map { it.id to it.how }

    private fun speaking() = lens.events.filterIsInstance<LensEvent.Speaking>().map { it.id to it.on }

    @Test
    fun `an answer is played from its first piece, and its end is told once`() {
        sound(7, 640)
        sound(7, 320)
        sound(7, 0)
        assertEquals(listOf(7 to 640, 7 to 320, 7 to 0), speaker.pieces)
        assertTrue(shell.ownVoice.covers(clock.now))
        assertTrue("not before it was heard", spoken().isEmpty())

        repeat(2) { shell.played(7) }
        assertEquals(listOf("nova-7" to "spoken"), spoken())
        assertEquals(listOf(7 to true, 7 to false), speaking())
        assertFalse(shell.ownVoice.covers(clock.now + 300))
    }

    @Test
    fun `the end of an answer without any sound is told too`() {
        sound(1_798_000_000, 0)
        shell.played(1_798_000_000)
        assertEquals(listOf("nova-1798000000" to "spoken"), spoken())
    }

    @Test
    fun `a stopped answer is told once, and its late pieces are not played`() {
        sound(7, 640)
        effect(LensEffect.StopSpeaking(7))
        sound(7, 640)
        shell.played(7)
        effect(LensEffect.StopSpeaking(7))
        assertEquals(1, speaker.pieces.size)
        assertEquals(1, speaker.stops)
        assertEquals(listOf("nova-7" to "stopped"), spoken())
    }

    @Test
    fun `an answer that is closed before its sound comes stays silent`() {
        effect(LensEffect.StopSpeaking(7))
        sound(7, 640)
        assertTrue(speaker.pieces.isEmpty())
        assertEquals(listOf("nova-7" to "stopped"), spoken())
    }

    @Test
    fun `when the line is lost an answer ends with what is there`() {
        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        sound(7, 640)
        line.receive(HubEvent.LinkChanged(Link.SEARCHING))
        assertEquals(listOf(7 to 640, 7 to 0), speaker.pieces)
        shell.played(7)
        assertEquals(listOf("nova-7" to "spoken"), spoken())
        assertFalse(shell.ownVoice.covers(clock.now + 300))

        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        line.receive(HubEvent.LinkChanged(Link.SEARCHING))
        assertEquals("nothing is heard now", 2, speaker.pieces.size)
    }

    @Test
    fun `a new answer takes the place of the old one`() {
        sound(7, 640)
        sound(8, 640)
        shell.played(7)
        assertEquals(listOf("nova-7" to "stopped"), spoken())
        assertEquals(listOf(7 to true, 7 to false, 8 to true), speaking())
        assertTrue(shell.ownVoice.covers(clock.now + 60_000))
    }

    @Test
    fun `a tick comes at its time,and a new one takes the place of the old one`() {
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
    fun `B2 the radio may rest, also while sound goes to the hub`() {
        startListening()
        shell.sending(true)
        assertEquals(0, locksHeld)

        saveBy(Saving(awake = true))
        assertEquals("at once, not at the next word", 1, locksHeld)
        saveBy(Saving())
        assertEquals(0, locksHeld)
    }

    @Test
    fun `B2 without the hub the radio may rest again`() {
        line.receive(HubEvent.LinkChanged(Link.CONNECTED))
        startListening()
        saveBy(Saving(awake = true))
        shell.sending(true)
        assertEquals(1, locksHeld)
        line.receive(HubEvent.LinkChanged(Link.SEARCHING))
        assertEquals(0, locksHeld)
        assertEquals("${Saving()}", body.calls.last())
    }

    @Test
    fun `B2 when the radio must stay awake, the lock is held only while sound goes to the hub`() {
        shell.start(emptyMap())
        saveBy(Saving(awake = true))
        startListening()
        assertEquals("nobody has spoken yet", 0, locksHeld)
        assertTrue(body.headOn)
        shell.sending(true)
        assertEquals(1, locksHeld)
        shell.sending(false)
        assertEquals(0, locksHeld)

        shell.sending(true)
        effect(LensEffect.Microphone(false))
        microphoneFollows()
        assertEquals(0, locksHeld)
        assertFalse(body.headOn)
        shell.sending(true)
        assertEquals("too late", 0, locksHeld)

        startListening()
        shell.sending(true)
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
        saveBy(Saving(awake = true))
        display(true)
        battery(30f)
        later.pass(5_000)
        startListening()
        shell.sending(true)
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

    @Test
    fun `each way to save power gets its own row with the mean of its readings`() {
        battery(30f)
        startListening()
        currents.clear()
        currents += listOf(-100_000, -140_000)
        later.pass(10_000)
        val how = Saving(together = 5, mic = "mic1")
        saveBy(how)
        assertTrue("$how" in body.calls)
        assertTrue("not for the lens", lens.events.none { (it as? LensEvent.FromHub)?.event is HubEvent.Message })
        later.pass(4_000)
        saveBy(Saving())

        val (first, second) = logs("power").takeLast(2)
        assertEquals("-120.0", first["ma"].toString())
        assertEquals("2", first["readings"].toString())
        assertEquals("1", first["together"].toString())
        assertEquals("5", second["together"].toString())
        assertEquals("\"mic1\"", second["way"].toString())
        assertEquals("no reading yet", null, second["ma"])
    }
}
