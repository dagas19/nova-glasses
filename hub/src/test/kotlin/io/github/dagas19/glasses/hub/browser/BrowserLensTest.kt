package io.github.dagas19.glasses.hub.browser

import io.github.dagas19.glasses.core.lens.LensEffect
import io.github.dagas19.glasses.core.lens.LensEvent
import io.github.dagas19.glasses.core.lens.Move
import io.github.dagas19.glasses.core.lens.Scene
import io.github.dagas19.glasses.core.link.HubEvent
import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Bye
import io.github.dagas19.glasses.core.wire.Frame
import io.github.dagas19.glasses.core.wire.Got
import io.github.dagas19.glasses.core.wire.Listen
import io.github.dagas19.glasses.core.wire.Ping
import io.github.dagas19.glasses.core.wire.Quiet
import io.github.dagas19.glasses.hub.fake.FakeLinks
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLensTest {
    private val links = FakeLinks()
    private val computerTalk = talk.copy(mic = COMPUTER)
    private val sampleTalk = talk.copy(mic = SAMPLE)
    private val stop = Listen(false)

    private fun lens(answers: (LensEvent) -> List<LensEffect> = { emptyList() }) = AnsweringLens(answers = answers)

    private fun onMove(move: Move, vararg effects: LensEffect) =
        lens { if (it is LensEvent.Moved && it.move == move) effects.toList() else emptyList() }

    private fun AnsweringLens.microphones() = events().filterIsInstance<LensEvent.Microphone>().map { it.open to it.trouble }

    @Test
    fun `a page is one lens on this computer`() {
        val lens = lens()
        withPage(lens, links) {
            until { links.connected.size == 1 }
            val link = links.connected.single()
            assertEquals("browser-$PAGE_ID" to true, link.id to link.local)
            link.send(Ping(3))
            until { lens.events().any { it is LensEvent.FromHub && it.event == HubEvent.Message(Ping(3)) } }

            val events = lens.events()
            assertEquals(mapOf("size" to "28"), (events[0] as LensEvent.Started).saved)
            assertTrue((events[1] as LensEvent.Display).on)
            assertEquals(HubEvent.LinkChanged(Link.CONNECTED), (events[2] as LensEvent.FromHub).event)
            assertTrue(events.any { it is LensEvent.TimeOfDay && Regex("""\d\d:\d\d""").matches(it.text) })
        }
        assertTrue(links.connected.isEmpty())
    }

    @Test
    fun `moves reach the lens in their order`() {
        val lens = lens()
        withPage(lens, links) {
            Move.entries.forEach { say("""{"t":"move","move":"$it"}""") }
            until { lens.events().filterIsInstance<LensEvent.Moved>().map { it.move } == Move.entries.toList() }
        }
    }

    @Test
    fun `B4 a picture is sent with its widths, and only when it changed`() {
        val lens = lens()
        lens.fake.shown = Scene(texts = listOf(Scene.Text(16f, 300f, 20f, "Four")))
        withPage(lens, links) {
            assertEquals("[40.0]", next("picture").getValue("widths").toString())
            repeat(3) { say("""{"t":"move","move":"TAP"}""") }
            until { lens.events().count { it is LensEvent.Moved } == 3 }
            lens.fake.shown = Scene(texts = listOf(Scene.Text(16f, 300f, 20f, "Changed")))
            say("""{"t":"move","move":"TAP"}""")
            assertTrue(next("picture").toString().contains("Changed"))
        }
    }

    @Test
    fun `brightness and saving are done by the page`() {
        val got = Got("card-7", "shown", 5)
        val lens = onMove(Move.BACK, LensEffect.Brightness(0.5f), LensEffect.Save("size", "32"), LensEffect.Send(got))
        withPage(lens, links) {
            say("""{"t":"move","move":"BACK"}""")
            assertEquals("""{"t":"brightness","level":0.5}""", next("brightness").toString())
            assertEquals("""{"t":"save","name":"size","value":"32"}""", next("save").toString())
            until { links.messages == listOf(stop, got) }
        }
    }

    private fun spoken() = links.messages.filterIsInstance<Got>().map { it.id to it.how }

    private fun AnsweringLens.speaking() = events().filterIsInstance<LensEvent.Speaking>().map { it.id to it.on }

    @Test
    fun `the end of an answer is told once, also when it had no sound`() {
        val lens = lens()
        withPage(lens, links) {
            until { links.connected.size == 1 }
            val link = links.connected.single()
            link.sound(7, ShortArray(640))
            link.sound(7, ShortArray(0))
            link.sound(7, ShortArray(0))
            link.sound(8, ShortArray(0))
            until { lens.speaking().size == 4 }
            assertEquals(listOf(7 to true, 7 to false, 8 to true, 8 to false), lens.speaking())
            assertEquals(listOf("nova-7" to "spoken", "nova-8" to "spoken"), spoken())
        }
    }

    @Test
    fun `a stopped answer is told once`() {
        val lens = onMove(Move.TAP, LensEffect.StopSpeaking(7))
        withPage(lens, links) {
            until { links.connected.size == 1 }
            links.connected.single().sound(7, ShortArray(640))
            say("""{"t":"move","move":"TAP"}""")
            until { lens.speaking() == listOf(7 to true, 7 to false) }
            links.connected.single().sound(7, ShortArray(0))
            links.connected.single().sound(8, ShortArray(0))
            until { spoken().size == 2 }
            assertEquals(listOf("nova-7" to "stopped", "nova-8" to "spoken"), spoken())
        }
    }

    @Test
    fun `a saved talk ends when only the name is listened for`() {
        val name = Listen(true, emptyList(), "en", captions = false)
        val lens = onMove(Move.TAP, LensEffect.Send(name))
        withPage(lens, links) {
            say("""{"t":"sample","play":true}""")
            say("""{"t":"move","move":"TAP"}""")
            until { lens.microphones() == listOf(true to null, false to null) }
            until { links.messages == listOf(stop, sampleTalk, stop) }
        }
    }

    @Test
    fun `only the newest tick comes, and not too early`() {
        lateinit var lens: AnsweringLens
        lens = lens {
            if (it is LensEvent.Moved) listOf(LensEffect.TickAt(it.atMs + 40), LensEffect.TickAt(it.atMs + 80)) else emptyList()
        }
        withPage(lens, links) {
            say("""{"t":"move","move":"TAP"}""")
            until { lens.events().any { it is LensEvent.Tick } }
            val moved = lens.events().first { it is LensEvent.Moved }.atMs
            assertTrue(lens.events().single { it is LensEvent.Tick }.atMs >= moved + 80)
        }
    }

    @Test
    fun `the button of the page opens the microphone and its sound reaches the hub`() {
        val lens = lens()
        withPage(lens, links) {
            sound(Frame.sound(0, 5, ShortArray(640)).toBytes())
            say("""{"t":"microphone","open":true}""")
            listOf(1000L, 1040L, 1080L).forEachIndexed { i, at -> sound(Frame.sound(i, at, ShortArray(640)).toBytes()) }
            say("""{"t":"microphone","open":false}""")
            until { links.messages.size == 3 }

            assertEquals(listOf(stop, computerTalk, stop), links.messages)
            assertEquals(listOf(true to null, false to null), lens.microphones())
            assertEquals(listOf(40L, 40L), links.soundTimes.zipWithNext { a, b -> b - a })
        }
    }

    @Test
    fun `a pause reaches the hub on the same clock as the sound, and only in a talk`() {
        withPage(lens(), links) {
            say("""{"t":"quiet","at":900,"ms":200}""")
            say("""{"t":"microphone","open":true}""")
            sound(Frame.sound(0, 1000, ShortArray(640)).toBytes())
            say("""{"t":"quiet","at":1040,"ms":200}""")
            until { links.messages.size == 3 }
            assertEquals(listOf(stop, computerTalk, Quiet(links.soundTimes.single() + 40, 200)), links.messages)
        }
    }

    @Test
    fun `B1 the lens opens and closes the microphone of the page`() {
        val lens = lens {
            when {
                it !is LensEvent.Moved -> emptyList()
                it.move == Move.TAP -> listOf(LensEffect.Send(talk.copy(mic = "mic8")), LensEffect.Microphone(true))
                else -> listOf(LensEffect.Send(stop), LensEffect.Microphone(false))
            }
        }
        withPage(lens, links) {
            say("""{"t":"move","move":"TAP"}""")
            assertTrue(next("microphone").getValue("open").jsonPrimitive.boolean)
            say("""{"t":"microphone","open":true}""")
            say("""{"t":"move","move":"DOUBLE_TAP"}""")
            assertEquals(false, next("microphone").getValue("open").jsonPrimitive.boolean)
            say("""{"t":"microphone","open":false}""")
            until { lens.microphones().size == 2 }
            assertEquals(listOf(stop, computerTalk, stop), links.messages)
        }
    }

    @Test
    fun `a microphone that does not open ends the talk and the lens hears why`() {
        val lens = onMove(Move.TAP, LensEffect.Send(talk), LensEffect.Microphone(true))
        withPage(lens, links) {
            say("""{"t":"move","move":"TAP"}""")
            say("""{"t":"microphone","open":false,"trouble":"No microphone."}""")
            until { links.messages.size == 3 }
            assertEquals(listOf(false to "No microphone."), lens.microphones())
            assertEquals(listOf(stop, computerTalk, stop), links.messages)
        }
    }

    @Test
    fun `without an engine key the page and the lens say what is missing`() {
        val lens = onMove(Move.TAP, LensEffect.Microphone(true))
        withPage(lens, links, engineReady = false) {
            val why = next("about").getValue("microphoneMissing").jsonPrimitive.content
            assertTrue(why, why.contains("Soniox key"))
            say("""{"t":"move","move":"TAP"}""")
            until { lens.microphones() == listOf(false to why) }
        }
    }

    @Test
    fun `a saved talk is asked for by its name and needs no microphone and no key`() {
        val lens = onMove(Move.TAP, LensEffect.Send(stop), LensEffect.Microphone(false))
        withPage(lens, links, engineReady = false) {
            say("""{"t":"sample","play":true}""")
            assertTrue(next("sample").getValue("playing").jsonPrimitive.boolean)
            sound(Frame.sound(0, 5, ShortArray(640)).toBytes())
            say("""{"t":"move","move":"TAP"}""")
            assertEquals(false, next("sample").getValue("playing").jsonPrimitive.boolean)
            until { lens.microphones() == listOf(true to null, false to null) }
            assertEquals(listOf(stop, sampleTalk, stop), links.messages)
            assertTrue(links.soundTimes.isEmpty())
        }
    }

    @Test
    fun `the microphone takes the place of a saved talk`() {
        withPage(lens(), links) {
            say("""{"t":"sample","play":true}""")
            say("""{"t":"microphone","open":true}""")
            until { links.messages.size == 4 }
            assertEquals(listOf(stop, sampleTalk, stop, computerTalk), links.messages)
        }
    }

    @Test
    fun `a page that was replaced is told and closed`() = withPage(lens(), links) {
        until { links.connected.size == 1 }
        links.connected.single().send(Bye("replaced"))
        next("replaced")
        assertEquals(1000.toShort(), closed())
    }

    @Test
    fun `a broken message closes the line`() = withPage(lens(), links) {
        say("no json")
        assertEquals(1003.toShort(), closed())
        until { links.connected.isEmpty() }
    }
}
