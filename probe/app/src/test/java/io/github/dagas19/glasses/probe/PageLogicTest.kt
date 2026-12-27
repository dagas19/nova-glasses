package io.github.dagas19.glasses.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLogicTest {
    private val host = FakeHost()

    private fun texts(page: Page) = Scene(Scene.WIDTH, Scene.HEIGHT) { text, size -> text.length * size * 0.5f }
        .also(page::draw).texts.joinToString(" ") { it.text }

    @Test
    fun `after a restart the touch page skips the step that was cut off`() {
        val before = TouchPage(host)
        assertTrue(before.begin())
        repeat(3) { before.onMove(Move.TAP) }
        assertEquals(1, before.index)

        val after = TouchPage(host)
        assertTrue(after.begin())
        assertEquals(2, after.index)
        assertEquals("DOUBLE_TAP", host.report.lines("touch_step_interrupted").single().getString("move"))

        assertTrue(TouchPage(host).begin())
        assertEquals("the kill is not repeated for ever", "3 TAP", host.saved[TouchPage.KEY_STEP])
    }

    @Test
    fun `cut off on the last step, the touch page ends and forgets`() {
        host.saved[TouchPage.KEY_STEP] = "${TouchPage(host).stepCount - 1} TAP BACK"
        assertFalse(TouchPage(host).begin())
        assertEquals(listOf("2 of 7 moves seen"), host.finished)
        assertFalse(TouchPage.KEY_STEP in host.saved)
    }

    @Test
    fun `starting again needs two swipes`() {
        val page = ResultPage(host)
        page.onMove(Move.FORWARD)
        page.onMove(Move.TAP)
        page.onMove(Move.BACK)
        assertEquals(0, host.restarts)
        assertTrue("Swipe = yes" in texts(page))
        page.onMove(Move.FORWARD)
        assertEquals(1, host.restarts)
    }

    @Test
    fun `without an address the result page never says finished`() {
        val page = ResultPage(host)
        assertTrue("finished" in texts(page))
        host.address = null
        val text = texts(page).lowercase()
        assertFalse("finished" in text || "done" in text)
        assertTrue("no wi-fi yet" in text)
    }

    @Test
    fun `the mirror page saves twice, once and not at all`() {
        val page = MirrorPage(host)
        page.onMove(Move.TAP)
        page.onMove(Move.DOUBLE_TAP)
        assertEquals(listOf("twice", "not at all"), host.report.lines("mirror").map { it.getString("seen") })
        assertEquals("once", Move.BACK.howOften())
        assertEquals(listOf("y 100 twice, y 292 not at all"), host.finished)
    }
}
