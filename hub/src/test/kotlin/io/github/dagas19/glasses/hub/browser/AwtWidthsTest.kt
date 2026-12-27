package io.github.dagas19.glasses.hub.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AwtWidthsTest {
    @Test
    fun `widths grow with the letters and with the size`() {
        val row = "Pwede bang may tumawag sa kanila?"
        assertEquals(0f, AwtWidths.width("", 28f))
        assertTrue(AwtWidths.width("iiii", 28f) < AwtWidths.width("MMMM", 28f))
        assertEquals(2 * AwtWidths.width(row, 14f), AwtWidths.width(row, 28f), 0.5f)
    }
}
