package radio.yl3ask.ft8yl.ui

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.google.android.material.slider.Slider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.GeneralVariables
import radio.yl3ask.ft8yl.MainActivity
import radio.yl3ask.ft8yl.R

class TxEditorTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: MainActivity
    private lateinit var shelf: VfoShelf

    @Before
    fun setUp() {
        val context = runner.targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val deadline = SystemClock.uptimeMillis() + 20_000
        var found: MainActivity? = null
        while (found == null && SystemClock.uptimeMillis() < deadline) {
            runner.runOnMainSync {
                found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().firstOrNull()
            }
            if (found == null) SystemClock.sleep(100)
        }
        activity = found ?: error("MainActivity did not resume")
        shelf = activity.findViewById(R.id.vfoShelf)
        while (activity.radioModel().coreInitialized.value != true && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100)
        }
        assertTrue("core did not start", activity.radioModel().coreInitialized.value == true)
    }

    @After
    fun tearDown() {
        if (::shelf.isInitialized) runner.runOnMainSync { shelf.close() }
    }

    private fun all(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    private fun textView(text: String): View =
        all(shelf.panel).first { it is TextView && it.text.toString().startsWith(text) }

    /** The scrolling choice list holding [text]. */
    private fun rowWith(text: String): HorizontalScrollView {
        var view: View = textView(text)
        while (view !is HorizontalScrollView) view = view.parent as View
        return view
    }

    @Test
    fun anUnchangedUpdateLeavesTheChoiceRowsWhereTheyAre() {
        runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onTxTap?.invoke() }
        SystemClock.sleep(500)
        runner.runOnMainSync { textView("Auto ").performClick() }
        SystemClock.sleep(300)
        lateinit var row: HorizontalScrollView
        runner.runOnMainSync {
            row = rowWith("Strong & Nearby")
            row.scrollTo(120, 0)
        }
        SystemClock.sleep(100)
        // The transmitter re-posts what it shows every slot; nothing in it changed here.
        runner.runOnMainSync {
            GeneralVariables.mutableHiddenCount.value = GeneralVariables.mutableHiddenCount.value ?: 0
        }
        SystemClock.sleep(300)
        runner.runOnMainSync {
            val now = rowWith("Strong & Nearby")
            assertSame("the row was rebuilt", row, now)
            assertEquals(120, now.scrollX)
        }
    }

    private fun touch(view: View, action: Int, part: Float) {
        val at = IntArray(2)
        view.getLocationInWindow(at)
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, at[0] + view.width * part, at[1] + view.height / 2f, 0)
        activity.window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Drag the slider in the row named [label] a few times, with and without the focus on it. */
    private fun dragSlider(label: String, saved: (Slider) -> Unit) {
        for ((part, focus) in listOf(0.2f to false, 0.8f to true, 0.4f to true, 0.9f to false)) {
            lateinit var slider: Slider
            runner.runOnMainSync {
                slider = sliderIn(label)
                if (focus) {
                    slider.isFocusableInTouchMode = true
                    slider.requestFocus()
                }
                touch(slider, MotionEvent.ACTION_DOWN, 0.5f)
            }
            SystemClock.sleep(50)
            runner.runOnMainSync { touch(slider, MotionEvent.ACTION_MOVE, part) }
            SystemClock.sleep(50)
            runner.runOnMainSync { touch(slider, MotionEvent.ACTION_UP, part) }
            SystemClock.sleep(300)
            runner.runOnMainSync {
                val now = sliderIn(label)
                assertEquals(slider.value, now.value)
                saved(now)
            }
        }
    }

    private fun sliderIn(label: String): Slider {
        val names = all(shelf.panel).filter { it is TextView && it.text.toString() == label }
        assertEquals("rows named $label", 1, names.size)
        return all(names.single().parent as ViewGroup).filterIsInstance<Slider>().single()
    }

    /** The VFO shelf's volume slider saves while it moves, and must survive the same drags. */
    @Test
    fun draggingTheTxLevelRedrawsOnce() {
        val before = AppContext.preferences().volume
        try {
            runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onRxTap?.invoke() }
            SystemClock.sleep(500)
            runner.runOnMainSync { textView("TX level ").performClick() }
            SystemClock.sleep(500)
            dragSlider("TX level") {
                assertEquals(it.value, AppContext.preferences().volume * 100, 0.5f)
            }
        } finally {
            AppContext.settings().setVolumePercent((before * 100).toInt())
        }
    }

    /** Letting go of a slider saves the setting and drops the focus, and each redraws the shelf. */
    @Test
    fun draggingTheWatchdogRedrawsOnce() {
        val before = AppContext.preferences().launchSupervision
        try {
            runner.runOnMainSync { activity.findViewById<LiquidTabBar>(R.id.nav_view).onTxTap?.invoke() }
            SystemClock.sleep(500)
            runner.runOnMainSync { textView("Timing").performClick() }
            SystemClock.sleep(500)
            dragSlider("Watchdog") {
                assertEquals(AppContext.preferences().launchSupervision, it.value.toInt() * 300_000)
            }
        } finally {
            AppContext.settings().setLaunchSupervision(before)
        }
    }
}
