package radio.yl3ask.ft8yl.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.view.ContextThemeWrapper
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

class TxBeaconTest {
    private val frame = 1 / 60f
    private val motion = BeaconMotion()

    private fun run(seconds: Float, sending: Boolean, lit: Boolean = true): List<Float> =
        List((seconds / frame).toInt()) {
            motion.step(frame, sending, lit)
            motion.phase
        }

    /** How far the waves went in each frame; the phase starts over at every whole wave. */
    private fun moves(phases: List<Float>) = phases.zipWithNext { a, b -> if (b < a - 0.5f) b + 1 - a else b - a }

    @Test
    fun theWavesStartSlowlyFromTheStillIcon() {
        run(1f, sending = false)
        assertEquals(0f, motion.phase, 0f)
        val moves = moves(run(2f, sending = true))
        assertTrue("jumped off", moves.first() < 0.1f * moves.last())
        for ((a, b) in moves.zipWithNext()) assertTrue("jerked", b - a < 0.002f && b >= a - 1e-4f)
        assertEquals(frame / BeaconMotion.WAVE_SECONDS, moves.last(), 1e-3f)
    }

    @Test
    fun theWavesComeToRestInTheStillIcon() {
        for (sent in listOf(0.05f, 0.3f, 1f, 1.4f, 1.7f, 2.1f)) {
            motion.reset(lit = true)
            run(sent, sending = true)
            val phases = run(1.6f, sending = false)
            for (move in moves(phases)) assertTrue("went back after $sent", move >= -1e-4f)
            assertEquals("not at rest after $sent", 0f, phases.last(), 0f)
            assertFalse("still moving after $sent", motion.step(frame, sending = false, lit = true))
            // The last moves are the smallest: it does not stop short.
            val last = moves(phases).filter { it > 0 }.last()
            assertTrue("stopped short after $sent: $last", last < 0.004f)
        }
    }

    @Test
    fun sendingAgainWhileItSettlesDoesNotJerk() {
        run(2f, sending = true)
        val settling = run(0.4f, sending = false)
        val again = moves(settling.takeLast(2) + run(1f, sending = true))
        for ((a, b) in again.zipWithNext()) assertTrue("jerked", abs(b - a) < 0.003f)
    }

    @Test
    fun theColourFadesWhenTxIsTurnedOff() {
        motion.reset(lit = true)
        val colours = List(30) {
            motion.step(frame, sending = false, lit = false)
            motion.colour
        }
        assertTrue("cut off", colours.first() > 0.9f)
        assertEquals(0f, colours.last(), 0f)
    }

    @Test
    fun aWaveFadesInFromBehindTheDotAndOutAtTheEdge() {
        assertEquals(0f, TxBeacon.opacity(TxBeacon.BIRTH), 0f)
        assertTrue(TxBeacon.opacity(TxBeacon.BIRTH + 1.6f) in 0.3f..0.7f)
        for (still in TxBeacon.STILL) assertEquals(1f, TxBeacon.opacity(still), 0f)
        assertEquals(0f, TxBeacon.opacity(TxBeacon.STILL.last() + TxBeacon.STEP), 0f)
    }

    @Test
    fun theStillIconIsGreyWhenOffAndAmberWhenOn() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val context = ContextThemeWrapper(target, R.style.Theme_FT8YL)
        val beacon = TxBeacon(context, ColorMatrix().apply { setSaturation(0f) })

        fun wave(lit: Boolean): Int {
            val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
            beacon.motion.reset(lit)
            beacon.draw(Canvas(bitmap), 0f, 0f, 240f)
            return bitmap.getPixel(194, 112) // the outer wave
        }
        val off = wave(lit = false)
        val on = wave(lit = true)
        assertEquals(Color.red(off), Color.blue(off))
        assertEquals(context.getColor(R.color.beacon_wave), on)
    }
}
