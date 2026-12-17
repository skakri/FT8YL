package radio.yl3ask.ft8yl.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioPopoverTest {
    private fun place(left: Int, top: Int, width: Int, height: Int = 200) =
        RadioPopover.place(left, top, width, height, screenWidth = 1000, margin = 10, gap = 4)

    @Test
    fun sitsAboveTheAnchorFromItsStart() {
        assertEquals(listOf(300, 600 - 200 - 4), place(left = 300, top = 600, width = 400).toList())
    }

    @Test
    fun staysOnScreenNearTheRightEdge() {
        assertEquals(1000 - 400 - 10, place(left = 900, top = 600, width = 400)[0])
    }

    @Test
    fun staysOnScreenNearTheLeftEdge() {
        assertEquals(10, place(left = 0, top = 600, width = 400)[0])
    }

    @Test
    fun neverGoesAboveTheScreen() {
        assertEquals(10, place(left = 300, top = 100, width = 400)[1])
    }
}
