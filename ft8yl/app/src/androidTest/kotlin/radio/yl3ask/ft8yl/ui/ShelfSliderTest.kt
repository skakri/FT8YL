package radio.yl3ask.ft8yl.ui

import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

class ShelfSliderTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val applied = mutableListOf<Int>()
    private val holds = mutableListOf<Boolean>()
    private var releases = 0

    /** The row, laid out at 600x120 inside a frame, and its Material slider. */
    private fun build(percent: Int): Pair<View, Slider?> {
        val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
        var row: View? = null
        runner.runOnMainSync {
            val frame = FrameLayout(context)
            row =
                ShelfSlider.make(
                    context,
                    ShelfColors(frame),
                    "RF gain",
                    percent,
                    true,
                    false,
                    { holds.add(it) },
                    { applied.add(it) },
                    { releases++ }
                )
            frame.addView(row, FrameLayout.LayoutParams(600, 120))
            frame.measure(
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY)
            )
            frame.layout(0, 0, 600, 120)
        }
        return row!! to find(row!!)
    }

    private fun find(view: View): Slider? {
        if (view is Slider) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun touch(slider: View, action: Int, x: Float) = runner.runOnMainSync {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, slider.height / 2f, 0)
        slider.dispatchTouchEvent(event)
        event.recycle()
    }

    @Test
    fun usesTheMaterialSlider() {
        val (_, slider) = build(40)
        assertTrue("no Material Slider in the row", slider != null)
        assertEquals(40f, slider!!.value)
    }

    @Test
    fun showingAValueSavesNothing() {
        val (_, slider) = build(40)
        runner.runOnMainSync { slider!!.value = 60f } // a value shown from settings
        assertTrue(applied.isEmpty())
        assertTrue(holds.isEmpty())
    }

    @Test
    fun releaseSavesTheValue() {
        val (_, slider) = build(40)
        val x = slider!!.width * 0.8f
        touch(slider, MotionEvent.ACTION_DOWN, x)
        touch(slider, MotionEvent.ACTION_MOVE, x)
        touch(slider, MotionEvent.ACTION_UP, x)
        assertEquals(listOf(true, false), holds)
        assertEquals(listOf(slider.value.roundToInt()), applied)
        assertNotEquals(40, applied.single())
        assertEquals(1, releases)
    }
}
