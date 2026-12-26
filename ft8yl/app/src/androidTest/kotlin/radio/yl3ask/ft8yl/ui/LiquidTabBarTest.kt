package radio.yl3ask.ft8yl.ui

import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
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
import radio.yl3ask.ft8yl.TxStatus

class LiquidTabBarTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: FrameLayout
    private lateinit var bar: LiquidTabBar
    private val picks = mutableListOf<Int>()
    private var txTaps = 0
    private var rxTaps = 0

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
            onTxTap = { txTaps++ }
            onRxTap = { rxTaps++ }
            setRxHz(7_074_000)
            setRxMode("FT8")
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
        tap(bar.slotCenter(1))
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

    private fun status(value: TxStatus) = runner.runOnMainSync { bar.setTxStatus(value) }

    @Test
    fun txTapReportsTxTapWhenEnabled() {
        status(TxStatus.ENABLED)
        tap(bar.txWingCenter())
        assertEquals(1, txTaps)
        assertTrue(picks.isEmpty())
    }

    @Test
    fun txTapReportsTxTapWhileTransmitting() {
        status(TxStatus.TRANSMITTING)
        tap(bar.txWingCenter())
        assertEquals(1, txTaps)
    }

    @Test
    fun txTapReportsTxTapWhenOff() {
        status(TxStatus.OFF)
        tap(bar.txWingCenter())
        assertEquals(1, txTaps)
    }

    @Test
    fun neckTapIsTxTap() {
        status(TxStatus.TRANSMITTING)
        tap((bar.dropRightEdge + bar.txWingCenter()) / 2)
        assertEquals(1, txTaps)
    }

    @Test
    fun rxShowsFrequencyAndMode() {
        runner.runOnMainSync { bar.setRxMode("FT4") }
        assertEquals("7.074\nFT4", bar.rxWingLabel)
    }

    @Test
    fun rxTapReportsOnlyRxTap() {
        tap(bar.rxWingCenter())
        settle()
        assertEquals(1, rxTaps)
        assertEquals(0, txTaps)
        assertTrue(picks.isEmpty())
        assertFalse(bar.isExpanded)
    }

    @Test
    fun dragFromRxWingIsNotRxTap() {
        val start = bar.rxWingCenter()
        touch(MotionEvent.ACTION_DOWN, start)
        touch(MotionEvent.ACTION_MOVE, start + 100f)
        touch(MotionEvent.ACTION_UP, start + 100f)
        assertEquals(0, rxTaps)
    }

    @Test
    fun rxAccessibilityClickReportsRxTap() {
        runner.runOnMainSync {
            val provider = bar.accessibilityNodeProvider
            provider.performAction(LiquidTabBar.RX_ID, AccessibilityNodeInfo.ACTION_CLICK, null)
        }
        assertEquals(1, rxTaps)
    }

    @Test
    fun txAccessibilityClickReportsTxTapWhenOff() {
        status(TxStatus.OFF)
        runner.runOnMainSync {
            val provider = bar.accessibilityNodeProvider
            provider.performAction(LiquidTabBar.TX_ID, AccessibilityNodeInfo.ACTION_CLICK, null)
        }
        assertEquals(1, txTaps)
    }

    @Test
    fun unavailableHidesTxWing() {
        status(TxStatus.UNAVAILABLE)
        assertFalse(bar.txWingShown)
    }

    @Test
    fun narrowHidesFrequencyFirst() {
        var narrow: LiquidTabBar? = null
        runner.runOnMainSync {
            val bar = newBar()
            bar.collapsible = false
            val width = (280 * bar.resources.displayMetrics.density).toInt()
            val frame = FrameLayout(bar.context)
            frame.addView(bar, FrameLayout.LayoutParams(width, 200))
            frame.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
            )
            frame.layout(0, 0, width, 200)
            narrow = bar
        }
        assertTrue(narrow!!.txWingShown)
        assertFalse(narrow!!.rxWingShown)
    }

    @Test
    fun wingsFollowDrag() {
        val before = bar.txWingCenter()
        val start = bar.anchorX
        touch(MotionEvent.ACTION_DOWN, start)
        touch(MotionEvent.ACTION_MOVE, start - 100f)
        touch(MotionEvent.ACTION_MOVE, start - 200f)
        touch(MotionEvent.ACTION_UP, start - 200f)
        assertEquals(before - 200f, bar.txWingCenter(), 2f)
    }

    @Test
    fun dragFromWingMovesDrop() {
        status(TxStatus.ENABLED)
        val start = bar.txWingCenter()
        val anchor = bar.anchorX
        touch(MotionEvent.ACTION_DOWN, start)
        touch(MotionEvent.ACTION_MOVE, start - 100f)
        touch(MotionEvent.ACTION_MOVE, start - 200f)
        touch(MotionEvent.ACTION_UP, start - 200f)
        assertEquals(anchor - 200f, bar.anchorX, 2f)
        assertEquals(0, txTaps)
    }

    @Test
    fun expandedWingsSitAtBarEnds() {
        expand()
        assertTrue(bar.rxWingCenter() < bar.slotCenter(0))
        assertTrue(bar.txWingCenter() > bar.slotCenter(4))
    }

    @Test
    fun shakyTxTapStillCountsInPortrait() {
        runner.runOnMainSync { bar.collapsible = false }
        status(TxStatus.TRANSMITTING)
        val x = bar.txWingCenter()
        val shake = 20 * bar.resources.displayMetrics.density / 2
        touch(MotionEvent.ACTION_DOWN, x)
        touch(MotionEvent.ACTION_MOVE, x - shake)
        touch(MotionEvent.ACTION_UP, x - shake)
        assertEquals(1, txTaps)
    }

    @Test
    fun txWingFlareIsTxTap() {
        status(TxStatus.ENABLED)
        val density = bar.resources.displayMetrics.density
        // Beyond the 40dp body, on the wing's outer foot, which is drawn in portrait only.
        runner.runOnMainSync { bar.collapsible = false }
        tap(bar.txWingCenter() + 28 * density)
        assertEquals(1, txTaps)
    }

    @Test
    fun clockStandsUnderTheDropAndFollowsIt() {
        runner.runOnMainSync { bar.setClock("12:34:56") }
        assertEquals("12:34:56", bar.clockLabel)
        assertEquals(bar.anchorX, bar.clockCenter, 1f)
        touch(MotionEvent.ACTION_DOWN, 500f)
        touch(MotionEvent.ACTION_MOVE, 350f)
        touch(MotionEvent.ACTION_MOVE, 300f)
        touch(MotionEvent.ACTION_UP, 300f)
        assertEquals(bar.anchorX, bar.clockCenter, 1f)
    }

    @Test
    fun clockIsCentredWhenTheBarStaysOpen() {
        runner.runOnMainSync {
            bar.collapsible = false
            bar.setClock("12:34:56")
        }
        assertEquals(500f, bar.clockCenter, 1f)
    }

    @Test
    fun clockCanBeReadButNotPressed() {
        var text: CharSequence? = null
        var pressed = true
        runner.runOnMainSync {
            bar.setClock("12:34:56")
            val provider = bar.accessibilityNodeProvider
            text = provider.createAccessibilityNodeInfo(LiquidTabBar.CLOCK_ID)?.contentDescription
            pressed = provider.performAction(LiquidTabBar.CLOCK_ID, AccessibilityNodeInfo.ACTION_CLICK, null)
        }
        assertEquals("12:34:56 UTC", text)
        assertFalse(pressed)
        assertTrue(picks.isEmpty())
    }

    /** A pixel in the outer foot's place, just above the clock line and outside the right wing. */
    private fun outerFootAlpha(): Int {
        var alpha = -1
        runner.runOnMainSync {
            val picture = android.graphics.Bitmap.createBitmap(1000, 200, android.graphics.Bitmap.Config.ARGB_8888)
            bar.draw(android.graphics.Canvas(picture))
            val density = bar.resources.displayMetrics.density
            val x = bar.txWingCenter() + 20 * density + 2 * density
            alpha = picture.getPixel(x.toInt(), (200 - 9 * density).toInt()) ushr 24
        }
        return alpha
    }

    @Test
    fun theSidesGoStraightDownInLandscape() {
        val (left, right) = bar.stripSpan()
        val density = bar.resources.displayMetrics.density
        assertEquals(bar.rxWingCenter() - 26 * density, left, 1f)
        assertEquals(bar.txWingCenter() + 20 * density, right, 1f)
        assertTrue("a foot is drawn beside the wing", outerFootAlpha() < 255)
    }

    @Test
    fun theSidesFlareIntoTheFullWidthStripInPortrait() {
        runner.runOnMainSync { bar.collapsible = false }
        assertEquals(255, outerFootAlpha())
    }

    @Test
    fun sendingTurnsTheTabRedOnlyWhenAnimationsAreOff() {
        status(TxStatus.TRANSMITTING)
        for (animated in listOf(true, false)) {
            var red = 0
            runner.runOnMainSync {
                bar.animated = { animated }
                val bitmap = android.graphics.Bitmap.createBitmap(1000, 200, android.graphics.Bitmap.Config.ARGB_8888)
                bar.draw(android.graphics.Canvas(bitmap))
                for (x in 0 until 1000) for (y in 0 until 200) if (bitmap.getPixel(x, y) == 0xFFD32F2F.toInt()) red++
            }
            assertEquals("animated $animated", animated, red == 0)
        }
    }
}
