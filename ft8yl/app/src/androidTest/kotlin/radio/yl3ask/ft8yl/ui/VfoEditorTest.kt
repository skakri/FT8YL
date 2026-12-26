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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.MainActivity
import radio.yl3ask.ft8yl.R

class VfoEditorTest {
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
        // The VFO needs the radio session's transmitter, made when the core is ready.
        while (activity.radioModel().coreInitialized.value != true && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100)
        }
        assertTrue("core did not start", activity.radioModel().coreInitialized.value == true)
    }

    @After
    fun tearDown() {
        if (::shelf.isInitialized) runner.runOnMainSync { shelf.close() }
    }

    private fun texts(view: View): List<String> = if (view is ViewGroup) {
        (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
    } else if (view is TextView) {
        listOf(view.text.toString())
    } else {
        emptyList()
    }

    @Test
    fun openVfoFillsShelfWithoutTitleRow() {
        runner.runOnMainSync { activity.openVfo() }
        // Not waitForIdleSync: the waterfall and clocks keep the main thread busy forever.
        SystemClock.sleep(500)
        runner.runOnMainSync {
            assertTrue(shelf.isOpen)
            assertTrue(activity.vfo().isShown)
            assertTrue(shelf.panel.childCount > 0)
            assertFalse(texts(shelf.panel).contains("VFO"))
        }
    }

    private fun chips(view: View): HorizontalScrollView? = when (view) {
        is HorizontalScrollView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { chips(view.getChildAt(it)) }
        else -> null
    }

    @Test
    fun theChipRowKeepsItsPlaceWhenStatesChangeTogether() {
        runner.runOnMainSync { activity.openVfo() }
        SystemClock.sleep(500)
        var before = 0
        runner.runOnMainSync {
            val row = chips(shelf.panel)!!
            row.scrollTo(100_000, 0)
            before = row.scrollX
            assertTrue("the row fits and cannot show this", before > 0)
            // Two changes before the next frame, as at the start of a transmission.
            activity.vfo().setWaterfallVisible(true)
            activity.vfo().setWaterfallVisible(false)
        }
        SystemClock.sleep(500)
        runner.runOnMainSync { assertEquals(before, chips(shelf.panel)!!.scrollX) }
    }

    @Test
    fun closingShelfHidesEditor() {
        runner.runOnMainSync {
            activity.openVfo()
            shelf.close()
        }
        // The editor empties once the closing slide ends.
        SystemClock.sleep(500)
        runner.runOnMainSync { assertFalse(activity.vfo().isShown) }
    }

    /** Opens the VFO controls so that they time out after [ms]. */
    private fun openBriefly(ms: Long) {
        activity.vfo().timeoutMs = ms
        activity.openVfo()
    }

    @Test
    fun theTimeoutSlidesTheControlsAwayWhole() {
        try {
            runner.runOnMainSync { openBriefly(400) }
            val deadline = SystemClock.uptimeMillis() + 5_000
            var open = true
            while (open && SystemClock.uptimeMillis() < deadline) {
                runner.runOnMainSync {
                    open = shelf.isOpen
                    if (!open && shelf.isShown) assertTrue("emptied before it slid away", shelf.panel.childCount > 0)
                }
                SystemClock.sleep(5)
            }
            assertFalse("still open", open)
            SystemClock.sleep(500)
            runner.runOnMainSync { assertFalse(activity.vfo().isShown) }
        } finally {
            runner.runOnMainSync { activity.vfo().timeoutMs = 30_000 }
        }
    }

    /** Runs [body] with the transmit controls pinned. */
    private fun withPin(body: () -> Unit) {
        val layout = AppContext.layout()
        try {
            runner.runOnMainSync { layout.shelfPinned = true }
            body()
        } finally {
            runner.runOnMainSync {
                activity.vfo().timeoutMs = 30_000
                layout.shelfPinned = false
                shelf.close()
            }
            SystemClock.sleep(500)
        }
    }

    @Test
    fun theTimeoutUncoversPinnedTransmitControls() = withPin {
        runner.runOnMainSync { openBriefly(300) }
        SystemClock.sleep(1_000)
        runner.runOnMainSync {
            assertFalse(activity.vfo().isShown)
            assertTrue(shelf.isOpen)
            assertTrue(shelf.pinned)
            assertTrue(shelf.panel.childCount > 0)
        }
    }

    @Test
    fun pinnedTransmitControlsComeBackWithTheApp() = withPin {
        runner.runOnMainSync { activity.moveTaskToBack(true) }
        SystemClock.sleep(1_500)
        runner.runOnMainSync {
            assertFalse(shelf.isOpen)
            assertEquals("still drawing in the background", 0, shelf.panel.childCount)
        }
        val context = runner.targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        SystemClock.sleep(2_000)
        runner.runOnMainSync {
            assertTrue(shelf.isOpen)
            assertTrue(shelf.pinned)
            assertTrue(shelf.panel.childCount > 0)
        }
    }

    @Test
    fun waterfallTouchIgnoredWhileClosed() {
        runner.runOnMainSync {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
            assertFalse(activity.vfo().onWaterfallTouch(shelf, event))
            event.recycle()
        }
    }
}
