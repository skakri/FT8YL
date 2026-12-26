package radio.yl3ask.ft8yl.ui

import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.R

class VfoShelfTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: FrameLayout
    private lateinit var bar: LiquidTabBar
    private lateinit var shelf: VfoShelf
    private var closed = 0

    @Before
    fun setUp() {
        AppContext.layout().setTabDrop(0.5f)
        runner.runOnMainSync {
            val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
            host = FrameLayout(context)
            bar = LiquidTabBar(context, null).apply {
                setMenu(R.menu.bottom_nav_menu)
                setSelected(R.id.menu_nav_calling_list)
                setRxHz(7_074_000)
                setRxMode("FT8")
            }
            shelf = VfoShelf(context, null).apply {
                this.bar = this@VfoShelfTest.bar
                onClosed = { closed++ }
                panel.addView(TextView(context).apply { height = 100 })
            }
            host.addView(shelf, FrameLayout.LayoutParams(1000, 600).apply { topMargin = 400 })
            host.addView(bar, FrameLayout.LayoutParams(1000, 200).apply { topMargin = 800 })
            portrait(false)
        }
    }

    @After
    fun tearDown() {
        AppContext.layout().setTabDrop(0.5f)
    }

    private fun portrait(collapsible: Boolean) {
        bar.collapsible = collapsible
        host.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
        )
        host.layout(0, 0, 1000, 1000)
    }

    private fun relayout() = runner.runOnMainSync {
        host.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
        )
        host.layout(0, 0, 1000, 1000)
    }

    private fun settle() = SystemClock.sleep(500)

    private fun open() {
        runner.runOnMainSync { shelf.open() }
        relayout()
        settle()
    }

    // Views outside a window report a (0, 0) screen origin, so these coordinates land in each view's
    // own frame: the panel is 1000x100 and the bar 1000x200.
    private fun down(x: Float, y: Float): Boolean {
        var swallowed = false
        runner.runOnMainSync {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            swallowed = shelf.dismissIfOutside(event)
            event.recycle()
        }
        return swallowed
    }

    @Test
    fun startsClosedAndHidden() {
        assertFalse(shelf.isOpen)
        assertEquals(View.GONE, shelf.visibility)
    }

    @Test
    fun openShowsShelfAndLiftsBar() {
        open()
        assertTrue(shelf.isOpen)
        assertEquals(View.VISIBLE, shelf.visibility)
        assertEquals(-shelf.panel.height.toFloat(), bar.translationY, 1f)
    }

    @Test
    fun theLiftedBarGivesUpItsNavigationBarPadding() {
        runner.runOnMainSync { bar.setPadding(0, 0, 0, 40) }
        relayout()
        val closed = bar.visibleTop
        open()
        assertEquals(closed - shelf.panel.height + 40, bar.visibleTop, 1f)
        runner.runOnMainSync { shelf.close() }
        settle()
        assertEquals(closed, bar.visibleTop, 1f)
    }

    @Test
    fun closeDropsBarAndReports() {
        open()
        runner.runOnMainSync { shelf.close() }
        settle()
        assertFalse(shelf.isOpen)
        assertEquals(0f, bar.translationY, 1f)
        assertEquals(View.GONE, shelf.visibility)
        assertEquals(1, closed)
    }

    @Test
    fun onClosedWaitsForTheSlide() {
        open()
        runner.runOnMainSync {
            shelf.close()
            assertEquals(0, closed)
        }
        settle()
        assertEquals(1, closed)
    }

    @Test
    fun outsideTouchKeptWhenShelfOwnsIt() {
        open()
        shelf.keepsOutsideTouches = { true }
        assertFalse(down(990f, 150f))
        assertTrue(shelf.isOpen)
    }

    @Test
    fun swipeDownOnAControlDoesNotClose() {
        open()
        val y = 50f
        val slop = 40 * bar.resources.displayMetrics.density
        runner.runOnMainSync {
            shelf.panel.getChildAt(0).setOnClickListener { }
            val now = SystemClock.uptimeMillis()
            for ((action, dy) in listOf(
                MotionEvent.ACTION_DOWN to 0f,
                MotionEvent.ACTION_MOVE to slop,
                MotionEvent.ACTION_MOVE to 2 * slop,
                MotionEvent.ACTION_UP to 2 * slop
            )) {
                val event = MotionEvent.obtain(now, now, action, 500f, 500f + y + dy, 0)
                shelf.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        settle()
        assertTrue(shelf.isOpen)
    }

    @Test
    fun toggleOpensThenCloses() {
        runner.runOnMainSync { shelf.toggle() }
        assertTrue(shelf.isOpen)
        runner.runOnMainSync { shelf.toggle() }
        assertFalse(shelf.isOpen)
    }

    @Test
    fun touchOutsideShelfAndBarClosesAndIsSwallowed() {
        open()
        assertTrue(down(990f, 150f))
        assertFalse(shelf.isOpen)
    }

    @Test
    fun aPinnedShelfLetsOutsideTouchesThroughAndStaysOpen() {
        open()
        shelf.pinned = true
        assertFalse(down(990f, 150f))
        assertTrue(shelf.isOpen)
        shelf.pinned = false
        assertTrue(down(990f, 150f))
        assertFalse(shelf.isOpen)
    }

    @Test
    fun touchInsideShelfKeepsItOpen() {
        open()
        assertFalse(down(500f, 10f))
        assertTrue(shelf.isOpen)
    }

    @Test
    fun touchOnBarKeepsItOpen() {
        open()
        assertFalse(down(bar.slotCenter(2), 190f))
        assertTrue(shelf.isOpen)
    }

    @Test
    fun touchWhileClosedPassesThrough() {
        assertFalse(down(990f, 150f))
    }

    @Test
    fun swipeDownCloses() {
        open()
        val y = 1000f - shelf.panel.height / 2f
        val slop = 40 * bar.resources.displayMetrics.density
        runner.runOnMainSync {
            val now = SystemClock.uptimeMillis()
            for ((action, dy) in listOf(
                MotionEvent.ACTION_DOWN to 0f,
                MotionEvent.ACTION_MOVE to slop,
                MotionEvent.ACTION_MOVE to 2 * slop,
                MotionEvent.ACTION_UP to 2 * slop
            )) {
                val event = MotionEvent.obtain(now, now, action, 500f, y - 400f + dy, 0)
                shelf.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        settle()
        assertFalse(shelf.isOpen)
    }

    @Test
    fun openShelfHoldsLandscapeBarExpanded() {
        runner.runOnMainSync {
            portrait(true)
            bar.idleTimeoutMs = 100
        }
        open()
        assertTrue(bar.isExpanded)
        SystemClock.sleep(400)
        assertTrue(bar.isExpanded)
        runner.runOnMainSync { bar.collapse() }
        assertTrue(bar.isExpanded)
    }

    @Test
    fun closingShelfLetsLandscapeBarTimeOut() {
        runner.runOnMainSync {
            portrait(true)
            bar.idleTimeoutMs = 100
        }
        open()
        runner.runOnMainSync { shelf.close() }
        SystemClock.sleep(800)
        assertFalse(bar.isExpanded)
    }

    @Test
    fun landscapeShelfSpansExpandedBar() {
        runner.runOnMainSync { portrait(true) }
        open()
        val (left, right) = bar.expandedSpan()
        assertEquals(left, shelf.panel.left.toFloat(), 2f)
        assertEquals(right, shelf.panel.right.toFloat(), 2f)
    }

    private fun assertStripMeetsPanel() {
        val (left, right) = bar.stripSpan()
        assertEquals(left, shelf.panel.left.toFloat(), 2f)
        assertEquals(right, shelf.panel.right.toFloat(), 2f)
        assertTrue(shelf.panel.width < 1000)
    }

    @Test
    fun theClockStripIsAsWideAsTheLandscapeShelf() {
        runner.runOnMainSync { portrait(true) }
        open()
        assertStripMeetsPanel()
    }

    @Test
    fun theShelfFollowsAWingThatGoesAwayWhileOpen() {
        runner.runOnMainSync { portrait(true) }
        open()
        runner.runOnMainSync { bar.setRxHz(0) }
        settle()
        relayout()
        assertStripMeetsPanel()
    }

    @Test
    fun aClosedShelfIsNotLaidOutAgainWhenTheBarChanges() {
        runner.runOnMainSync { portrait(true) }
        settle()
        relayout()
        runner.runOnMainSync { bar.setRxHz(14_074_000) }
        settle()
        assertFalse("the screen is laid out again for a closed shelf", host.isLayoutRequested)
    }

    /** A pinned shelf opens while the turned screen is still being built, before the bar has a size. */
    @Test
    fun aShelfOpenedBeforeTheFirstLayoutStillFitsTheBar() {
        runner.runOnMainSync {
            host.removeAllViews()
            val context = bar.context
            bar = LiquidTabBar(context, null).apply { setMenu(R.menu.bottom_nav_menu) }
            shelf = VfoShelf(context, null).apply {
                this.bar = this@VfoShelfTest.bar
                panel.addView(TextView(context).apply { height = 100 })
                open()
            }
            host.addView(shelf, FrameLayout.LayoutParams(1000, 600))
            host.addView(bar, FrameLayout.LayoutParams(1000, 200))
        }
        relayout()
        settle()
        relayout()
        assertStripMeetsPanel()
    }

    @Test
    fun portraitShelfIsFullWidth() {
        open()
        assertEquals(0, shelf.panel.left)
        assertEquals(1000, shelf.panel.right)
    }

    @Test
    fun panelUsesBarSurface() {
        assertEquals(bar.surfaceColor, shelf.panelColor)
    }
}
