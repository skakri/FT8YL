package radio.yl3ask.ft8yl.ui

import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import radio.yl3ask.ft8yl.AppContext
import radio.yl3ask.ft8yl.R

class LiquidTabBarTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: FrameLayout
    private lateinit var bar: LiquidTabBar
    private val picks = mutableListOf<Int>()

    @Before
    fun setUp() {
        AppContext.layout().setTabDrop(0.5f)
        runner.runOnMainSync {
            bar = newBar()
            host = FrameLayout(bar.context)
            host.addView(bar, FrameLayout.LayoutParams(1000, 200))
            host.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
            )
            host.layout(0, 0, 1000, 200)
        }
    }

    private fun newBar(): LiquidTabBar {
        val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
        return LiquidTabBar(context, null).apply {
            setMenu(R.menu.bottom_nav_menu)
            setSelected(R.id.menu_nav_calling_list)
            onPick = { picks.add(it) }
            collapsible = true
        }
    }

    @After
    fun tearDown() {
        AppContext.layout().setTabDrop(0.5f)
    }

    private fun touch(action: Int, x: Float, y: Float = 180f) = runner.runOnMainSync {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        bar.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun tap(x: Float) {
        touch(MotionEvent.ACTION_DOWN, x)
        touch(MotionEvent.ACTION_UP, x)
    }

    private fun settle(ms: Long = 600) = SystemClock.sleep(ms)

    private fun expand() {
        tap(bar.anchorX)
        settle()
        assertTrue(bar.isExpanded)
    }

    @Test
    fun tapDropExpandsThenPickCollapsesAndReports() {
        assertFalse(bar.isExpanded)
        expand()
        tap(bar.slotCenter(2))
        settle()
        assertEquals(listOf(R.id.menu_nav_spectrum), picks)
        assertFalse(bar.isExpanded)
    }

    @Test
    fun tappingActiveTabCollapsesWithoutPick() {
        expand()
        tap(bar.slotCenter(0))
        settle()
        assertTrue(picks.isEmpty())
        assertFalse(bar.isExpanded)
    }

    @Test
    fun idleTimeoutCollapses() {
        runner.runOnMainSync { bar.idleTimeoutMs = 1000 }
        expand()
        settle(1000)
        assertFalse(bar.isExpanded)
    }

    @Test
    fun outsideTouchCollapses() {
        expand()
        var consumed = true
        runner.runOnMainSync {
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
            consumed = bar.dismissIfOutside(down)
            down.recycle()
        }
        settle()
        // The dismissing tap must not also press what lies underneath (ENABLE TX, a call row).
        assertTrue(consumed)
        assertFalse(bar.isExpanded)
    }

    @Test
    fun notCollapsibleStaysExpandedCentred() {
        runner.runOnMainSync { bar.collapsible = false }
        settle()
        assertTrue(bar.isExpanded)
        tap(bar.slotCenter(0))
        settle()
        assertTrue(bar.isExpanded)
        touch(MotionEvent.ACTION_DOWN, 500f)
        touch(MotionEvent.ACTION_MOVE, 200f)
        touch(MotionEvent.ACTION_UP, 200f)
        assertEquals(500f, bar.anchorX, 1f)
    }

    @Test
    fun dragMovesDropAndSaves() {
        touch(MotionEvent.ACTION_DOWN, 500f)
        touch(MotionEvent.ACTION_MOVE, 350f)
        touch(MotionEvent.ACTION_MOVE, 200f)
        touch(MotionEvent.ACTION_UP, 200f)
        settle()
        assertEquals(0.2f, AppContext.layout().tabDrop.value, 0.02f)
        assertFalse(bar.isExpanded)
    }

    @Test
    fun dropStaysOnScreen() {
        touch(MotionEvent.ACTION_DOWN, 500f)
        touch(MotionEvent.ACTION_MOVE, -500f)
        touch(MotionEvent.ACTION_MOVE, -2000f)
        touch(MotionEvent.ACTION_UP, -2000f)
        assertTrue(bar.anchorX - bar.collapsedHalfExtent >= 0f)
        assertEquals(bar.anchorX / 1000f, AppContext.layout().tabDrop.value, 0.01f)
    }

    @Test
    fun selectedFollowsSetSelected() {
        runner.runOnMainSync { bar.setSelected(R.id.menu_nav_history) }
        assertEquals(R.id.menu_nav_history, bar.shownId)
    }

    @Test
    fun slideAcrossOpenBarPicksNothing() {
        expand()
        touch(MotionEvent.ACTION_DOWN, bar.slotCenter(1))
        touch(MotionEvent.ACTION_MOVE, bar.slotCenter(2))
        touch(MotionEvent.ACTION_MOVE, bar.slotCenter(3))
        touch(MotionEvent.ACTION_UP, bar.slotCenter(3))
        settle()
        assertTrue(picks.isEmpty())
        assertTrue(bar.isExpanded)
    }

    @Test
    fun tapDuringExpandIsIgnored() {
        tap(bar.anchorX)
        tap(bar.anchorX)
        settle()
        assertTrue(picks.isEmpty())
        assertTrue(bar.isExpanded)
    }

    @Test
    fun dropStaysClearOfSideInsets() {
        runner.runOnMainSync { bar.setPadding(100, 0, 100, 0) }
        touch(MotionEvent.ACTION_DOWN, 500f)
        touch(MotionEvent.ACTION_MOVE, -500f)
        touch(MotionEvent.ACTION_MOVE, -2000f)
        touch(MotionEvent.ACTION_UP, -2000f)
        assertTrue(bar.anchorX - bar.collapsedHalfExtent >= 100f)
    }

    @Test
    fun newBarStartsCollapsed() {
        expand()
        var fresh: LiquidTabBar? = null
        runner.runOnMainSync { fresh = newBar() }
        assertFalse(fresh!!.isExpanded)
    }
}
