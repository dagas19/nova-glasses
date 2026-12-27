package io.github.dagas19.glasses.core.lens

import io.github.dagas19.glasses.core.link.Link
import io.github.dagas19.glasses.core.wire.Trouble
import io.github.dagas19.glasses.core.wire.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every screen, reached the way a wearer reaches it. */
val allScreens: Map<String, () -> Wearer> = linkedMapOf(
    "01-hello-not-linked" to { Wearer(emptyMap(), Link.NOT_PAIRED) },
    "02-hello-connected" to { Wearer(emptyMap()) },
    "03-three-moves" to { Wearer(emptyMap()).apply { does(Move.TAP) } },
    "04-home" to { Wearer() },
    "05-home-no-wifi-charging" to { Wearer(link = Link.NO_WIFI).apply { tell(LensEvent.Battery(100, 30f, true, now)) } },
    "06-home-short-text" to { Wearer().apply { card("The table is booked", title = "Ana") } },
    "07-home-long-text" to { Wearer().apply { card(LONG, title = "Build") } },
    "08-text-open" to { Wearer().apply { card(TABLE, title = "Ana"); does(Move.TAP) } },
    "09-text-open-pages" to { Wearer().apply { card(LONG, title = "Build"); does(Move.TAP) } },
    "10-translate-ready" to { Wearer().apply { does(Move.FORWARD) } },
    "11-translate-searching" to { Wearer(link = Link.SEARCHING).apply { does(Move.FORWARD) } },
    "12-translate-not-linked" to { Wearer(link = Link.NOT_PAIRED).apply { does(Move.FORWARD) } },
    "13-translate-just-started" to { Wearer().apply { starts() } },
    "14-translate-one-person" to { Wearer().apply { starts(); people("A"); hears(1, 0f); line(1, 1, "Bukas ang palengke ng alas singko", ""); after(200) } },
    "15-translate-in-place" to {
        Wearer().apply {
            starts(); people("A"); line(1, 1, "", "The market opens at five.", open = false); after(3000)
            hears(1, -50f); line(2, 1, "bago mag alas siyete", "Come early. The good fish is gone"); after(200)
        }
    },
    "16-translate-three-people" to { threePeople() },
    "16b-translate-without-places" to { threePeople().apply { hears(null); after(900) } },
    "17-translate-new-voice" to { threePeople().apply { ride(); after(100); hears(2, -80f); after(200) } },
    "18-translate-behind-and-unsure" to { threePeople().apply { ride(); line(4, null, "Jeg har plass", "I have"); hears(9, 170f); after(200) } },
    "19-translate-gap" to {
        threePeople().apply {
            ride(); after(200); loseSound(); after(200)
            hears(2, -80f); line(5, 2, "", "See you at six."); after(200)
        }
    },
    "20-translate-too-fast" to { tooFast() },
    "21-translate-older" to { tooFast().apply { does(Move.BACK) } },
    "22-translate-new-text-waits" to { threePeople().apply { card("The build is ready"); after(200) } },
    "23-translate-paused" to { threePeople().apply { does(Move.TAP) } },
    "24-translate-no-sound" to { Wearer().apply { starts(); after(10_100) } },
    "25-translate-no-connection" to { threePeople().apply { link(Link.SEARCHING); after(2_100) } },
    "26-translate-no-wifi" to { Wearer(link = Link.NO_WIFI).apply { starts(); after(2_100) } },
    "27-translate-engine-trouble" to { threePeople().apply { hub(Trouble("engine_limit", "Translation is out of credit.")) } },
    "28-translate-engine-waits" to { Wearer().apply { starts(); hub(Trouble("engine_quiet", "Nobody speaks.")) } },
    "28b-translate-closed-by-itself" to { threePeople().apply { microphoneCloses("Nobody spoke for 2 minutes.") } },
    "29-translate-no-microphone" to { Wearer().apply { microphoneTrouble = "Another app uses it."; starts() } },
    "30-status" to { Wearer().apply { does(Move.FORWARD, Move.FORWARD) } },
    "31-settings" to { settings() },
    "32-settings-brightness" to { settings().apply { does(Move.TAP) } },
    "33-settings-language" to { settings().apply { does(Move.BACK, Move.BACK, Move.BACK, Move.BACK, Move.TAP, Move.FORWARD, Move.FORWARD) } },
    "33b-settings-height" to { settings().apply { does(Move.BACK, Move.TAP) } },
    "34-captions-small" to { threePeople(CaptionSize.SMALL) },
    "35-captions-large" to { threePeople(CaptionSize.LARGE) },
    "36-move-heard" to { Wearer().apply { does(Move.BACK) } },
    "37-lens-off" to { Wearer().apply { display(false) } },
    "38-home-no-temperature" to { Wearer().apply { after(2 * 3_600_000) } },
    "39-home-cold-without-nova" to { Wearer(withoutNova).apply { hub(Weather(-12)) } },
    "40-nova-asking" to { Wearer().apply { nova(1, "") } },
    "41-nova-answering" to { Wearer().apply { nova(1, "It is 11:20 in Tokyo"); speaking(1, true) } },
    "42-nova-answered" to { Wearer().apply { nova(1, "It is 11:20 in Tokyo.", done = true) } },
    "43-nova-long" to { Wearer().apply { nova(1, LONG, done = true, ask = LONG) } },
    "44-nova-over-captions" to { threePeople().apply { nova(1, "It is 11:20 in Tokyo.", done = true) } },
    "45-captions-small-full" to { fast(CaptionSize.SMALL) },
    "46-captions-large-full" to { fast(CaptionSize.LARGE) },
    "47-captions-large-notice" to { fast(CaptionSize.LARGE).apply { link(Link.NO_WIFI); after(2_100) } },
    "48-captions-small-notice" to { fast(CaptionSize.SMALL).apply { link(Link.NO_WIFI); after(2_100) } },
    "49-status-charging" to { Wearer().apply { does(Move.FORWARD, Move.FORWARD); tell(LensEvent.Battery(100, 30f, true, now)) } },
    "50-translate-ready-engine-trouble" to {
        Wearer().apply { does(Move.FORWARD); hub(Trouble("engine_limit", "Translation is out of credit.")) }
    },
)

private const val TABLE = "The table is booked for seven. Ask for the one by the window."
private const val LONG = "The tests are done: 212 of 240 passed. The other 28 fail for one reason, the clock of the test " +
    "computer is an hour behind. Set the clock and start them again.\nIt takes about four minutes. Nothing else has to be done today."

private fun settings() = Wearer().apply { does(Move.FORWARD, Move.FORWARD, Move.TAP) }

internal fun threePeople(size: CaptionSize = CaptionSize.NORMAL) = Wearer(welcomed + ("captionSize" to "${size.size.toInt()}")).apply {
    starts()
    people("A", "B", "C")
    line(1, 1, "", "Are we still going at six?", open = false)
    after(1500)
    line(2, 2, "", "Yes, but the van is late, so bring some water.", open = false)
    after(2500)
    hears(3, 60f)
    line(3, 3, "sinong sasabay", "I can drive. Who else")
    after(200)
}

private fun Wearer.ride() = line(3, 3, "", "I can drive. Who else needs a ride?", open = false)

private fun tooFast() = fast(CaptionSize.NORMAL)

private fun fast(size: CaptionSize) = threePeople(size).apply {
    val said = listOf("Me.", "Me too, and my brother comes with us.", "Then we need two cars.", "Fine, I will ask Leo for his.", "Call him now, please.")
    ride()
    said.forEachIndexed { i, text ->
        after(150)
        line(4 + i, i % 2 + 1, "", text, open = false)
    }
    after(150)
    line(20, 3, "sandali", "")
    after(150)
}

class ScreensTest {
    @Test
    fun `B5 every screen stays in the seen part of the lens and lights at most 10 percent`() {
        val pictures = allScreens.mapValues { (_, wearer) -> wearer().scene.draw() }
        pictures.forEach { (name, picture) -> picture.saveShot(name) }
        sheet(pictures).saveShot("sheet")
        for ((name, picture) in pictures) {
            val lit = picture.lit()
            assertTrue("$name lights ${lit.size} pixels", lit.size <= Scene.WIDTH * Scene.HEIGHT / 10)
            val outside = lit.filter { (x, y) -> x !in 16..464 || y !in 160..512 }
            assertEquals("$name has light outside", emptyList<Pair<Int, Int>>(), outside.take(5))
        }
    }

    @Test
    fun `no text touches another one`() {
        for ((name, wearer) in allScreens) {
            val texts = wearer().scene.texts
            for ((i, a) in texts.withIndex()) for (b in texts.drop(i + 1)) {
                val gapX = maxOf(b.x - (a.x + letters.width(a.text, a.size)), a.x - (b.x + letters.width(b.text, b.size)))
                val gapY = maxOf(b.y - b.size * 0.75f - (a.y + a.size * 0.22f), a.y - a.size * 0.75f - (b.y + b.size * 0.22f))
                assertTrue("$name: '${a.text}' and '${b.text}'", gapX >= 3 || gapY >= 0)
            }
        }
    }

    @Test
    fun `S8 the wave shows while the microphone is open, and never else`() {
        for ((name, wearer) in allScreens) {
            val w = wearer()
            assertEquals(name, w.microphoneOpen, w.scene.waves)
            val word = w.scene.texts.map { it.text }.singleOrNull { it in setOf("Translating", "Waiting", "Listening", "Say \"Nova\"") }
            if (!w.microphoneOpen) assertEquals(name, null, word)
            if (w.scene.has("Tap to pause") || w.atHome) assertEquals(name, w.microphoneOpen, word != null)
            if (w.scene.has("No translation now.") || w.scene.has("No connection.")) assertEquals(name, "Listening", word)
        }
    }

    @Test
    fun `no word touches the wave`() {
        for ((name, wearer) in allScreens) {
            val scene = wearer().scene
            val wave = scene.wave ?: continue
            for (text in scene.texts.filter { it.y == Look.FLOOR }) {
                val end = text.x + letters.width(text.text, text.size)
                val clear = end <= wave.points.first().x - 8 || text.x >= wave.points.last().x + 8
                assertTrue("$name: '${text.text}' ${text.x} to $end", clear)
            }
        }
    }

    @Test
    fun `time, temperature and battery stand on every screen, once`() {
        for ((name, wearer) in allScreens - "37-lens-off" - "38-home-no-temperature") {
            val w = wearer()
            for (part in listOf("10:24", "°", " %")) {
                val found = w.scene.texts.filter { part in it.text && (it.y == Look.TOP || w.atHome) }
                assertEquals("$name: $part", 1, found.size)
            }
        }
    }

    @Test
    fun `what a tap does now stands always at the same place`() {
        for ((name, wearer) in allScreens) {
            for (hint in wearer().scene.texts.filter { it.text.startsWith("Tap ") }) {
                assertEquals(name, 496f, hint.y)
                assertEquals(name, 456f, hint.x + letters.width(hint.text, hint.size), 0.01f)
            }
        }
    }
}
