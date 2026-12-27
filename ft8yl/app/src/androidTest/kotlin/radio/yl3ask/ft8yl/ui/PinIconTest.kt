package radio.yl3ask.ft8yl.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

class PinIconTest {
    /** The button, twice the size of the icon in its middle. */
    private val size = 480
    private val board = (size / 4 + PinIcon.BOARD * size / 48).toInt()
    private val context =
        ContextThemeWrapper(InstrumentationRegistry.getInstrumentation().targetContext, R.style.Theme_FT8YL)
    private val icon = PinIcon(context, idleGrey(0x99FFFFFF.toInt(), Color.BLACK), Color.BLUE)

    private fun at(depth: Float): Bitmap {
        val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.depth = depth
        icon.setBounds(size / 4, size / 4, size * 3 / 4, size * 3 / 4)
        icon.draw(Canvas(picture))
        return picture
    }

    private fun Bitmap.pixels(rows: IntRange) =
        rows.flatMap { y -> (0 until size).map { x -> getPixel(x, y) } }.filter { Color.alpha(it) > 200 }

    private fun isAmber(pixel: Int) = Color.red(pixel) > Color.blue(pixel) + 80

    @Test
    fun outItIsGreyAndTouchesNothing() {
        val out = at(0f)
        assertTrue("no pin", out.pixels(0 until board).size > 3000)
        assertTrue("in colour", out.pixels(0 until board).none(::isAmber))
        assertEquals("a board without a pin in it", 0, out.pixels(board until size).size)
        // Nothing is cut off: its edges are clear.
        for (i in 0 until size) {
            for (pixel in listOf(
                out.getPixel(i, 0),
                out.getPixel(0, i),
                out.getPixel(size - 1, i),
                out.getPixel(i, board - 2)
            )) {
                assertTrue("cut at an edge", Color.alpha(pixel) < 40)
            }
        }
    }

    @Test
    fun inItIsAmberAndStandsInTheBoard() {
        val pinned = at(1f)
        assertTrue("not in colour", pinned.pixels(0 until board).count(::isAmber) > 5000)
        assertTrue("it does not reach the board", pinned.pixels(board - 4 until board - 1).isNotEmpty())
        val below = pinned.pixels(board + 1 until size)
        assertTrue("no board", below.isNotEmpty())
        assertTrue("the needle shows through the board", below.all { Color.blue(it) > 200 && Color.red(it) < 60 })
        // The head has come down: the top of the icon is empty.
        assertEquals(0, pinned.pixels(0 until size * 3 / 8).size)
    }
}
