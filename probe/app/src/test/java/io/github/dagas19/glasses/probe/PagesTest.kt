package io.github.dagas19.glasses.probe

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Draws every page as data, checks the layout, and writes it to build/pages so it can be made into a picture. */
class PagesTest {
    private val host = FakeHost().apply {
        SUMMARIES.forEachIndexed { i, text -> save(MainActivity.KEY_SUMMARY + i, text) }
    }

    @Test
    fun `every page fits the lens`() {
        val about = AboutPage(host).apply {
            rows = listOf(
                "Model: RG-glasses", "Android: 12, API 32", "Build: SKQ1.240613.001 release-keys and more text",
                "Type id: not readable", "RAM: 2.0 GB, free disk: 20.1 GB", "Screen: 480 x 640, 240 dpi",
                "WebView: 95.0.4638.74", "Google services: no", "Battery: 88 %",
            )
        }
        save("1-about", 0, about)
        MicPage.State.entries.forEach { state ->
            save("2-mic-$state", 1, MicPage(host).apply {
                this.state = state
                rows = listOf("Mic 8 ch: peak 43%, zeros 0%", "Call 16k: only zeros", "Mic 4 ch: silenced by system") +
                    List(3) { "Mic 48k: mask 0x10: Cannot create AudioRecord" }
            })
        }
        listOf(false, true).forEach { asking ->
            save("3-speaker-$asking", 2, SpeakerPage(host).apply {
                volume = "Volume: 8 of 15"
                this.asking = asking
            })
        }
        val touch = TouchPage(host)
        repeat(touch.stepCount) { i ->
            touch.index = i
            touch.seen = List(4) { "+1234 ms  22 DPAD_RIGHT down" }
            save("4-touch-${'a' + i}", 3, touch)
        }
        EdgesPage.Step.entries.forEach { step ->
            save("5-edges-$step", 4, EdgesPage(host).apply { this.step = step })
        }
        save("6-sizes", 5, SizesPage(host))
        listOf(false, true).forEach { save("7-mirror-$it", 6, MirrorPage(host).apply { second = it }) }
        save("8-wifi", 7, WifiPage(host))
        save("9-wear-start", 8, WearPage(host).apply { waitSeconds = 109 })
        save("9-wear-back", 8, WearPage(host).apply { pickedUp = true })
        save("9-wear-result", 8, WearPage(host).apply {
            results = listOf("Screen still ours: no", "App was stopped: yes", "Holes in the time stamps: 12") +
                List(4) { "  61 s, killed" }
        })
        save("result", 9, ResultPage(host))
        save("result-again", 9, ResultPage(host).apply { askingToRestart = true })
        host.address = null
        save("result-no-wifi", 9, ResultPage(host))
        save("failure", 0, about) { drawFailure(it, "java.lang.IllegalStateException: " + "some long reason ".repeat(12)) }
    }

    private fun save(name: String, number: Int, page: Page, draw: (Scene) -> Unit = page::draw) {
        val scene = Scene(Scene.WIDTH, Scene.HEIGHT) { text, size -> text.length * size * 0.5f }
        draw(scene)
        if (page.hasFooter) scene.footer(footer(number, page))
        if (page !is EdgesPage) checkLayout(name, page, scene)

        val texts = scene.texts.map { JSONObject().put("x", it.x).put("y", it.y).put("size", it.size).put("text", it.text) }
        val lines = scene.lines.map { JSONArray(listOf(it.x1, it.y1, it.x2, it.y2)) }
        val folder = File("build/pages").apply { mkdirs() }
        folder.resolve("$name.json").writeText(JSONObject().put("texts", texts).put("lines", lines).toString())
    }

    private fun checkLayout(name: String, page: Page, scene: Scene) {
        for (text in scene.texts) {
            val top = text.y - text.size * 0.8f
            val bottom = text.y + text.size * 0.25f
            val testLine = page is MirrorPage && text.y == 100f
            assertTrue("$name: outside the safe band: $text", testLine || (top >= 160 && bottom <= 512))
            assertTrue("$name: too small: $text", page is SizesPage || text.size >= 22)
        }
        val rows = scene.texts.filter { it.text != ">" }.sortedBy { it.y }
        rows.zipWithNext().forEach { (a, b) ->
            assertTrue("$name: rows touch: $a $b", b.y - a.y >= b.size * 0.95f)
        }
    }

    private companion object {
        val SUMMARIES = listOf(
            "RG-glasses, API 32", "Mic 8 ch works", "heard", "7 of 7 moves seen", "160 to 500", "22 px",
            "y 100 twice, y 292 not at all", "internet in 12.3 s", "kept yes, stopped no, holes 12",
        )
    }
}
