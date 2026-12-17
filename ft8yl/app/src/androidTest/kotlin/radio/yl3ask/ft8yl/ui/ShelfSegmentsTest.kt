package radio.yl3ask.ft8yl.ui

import android.view.ContextThemeWrapper
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

/** A handful of choices in a shelf row are one connected Material button group. */
class ShelfSegmentsTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = ContextThemeWrapper(runner.targetContext, R.style.Theme_FT8YL)
    private val picks = mutableListOf<Int>()

    private fun build(enabled: List<Boolean> = listOf(true, true, true)): MaterialButtonToggleGroup {
        var group: MaterialButtonToggleGroup? = null
        runner.runOnMainSync {
            group = ShelfSegments.make(context, listOf("Off", "Rig", "Fake It"), 1, enabled) { picks.add(it) }
        }
        return group!!
    }

    @Test
    fun aFewChoicesAreAConnectedGroup() {
        val group = build()
        assertEquals(3, group.childCount)
        assertTrue(group.isSingleSelection)
        assertTrue((group.getChildAt(1) as MaterialButton).isChecked)
        assertFalse((group.getChildAt(0) as MaterialButton).isChecked)
    }

    @Test
    fun theGroupIsChipHeight() {
        val group = build()
        var height = 0
        runner.runOnMainSync {
            group.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            height = group.measuredHeight
        }
        assertEquals((ShelfChip.HEIGHT_DP * context.resources.displayMetrics.density).roundToInt(), height)
    }

    @Test
    fun aTapReportsItsChoiceAndADisabledOneNothing() {
        val group = build(listOf(true, true, false))
        runner.runOnMainSync {
            group.getChildAt(0).performClick()
            group.getChildAt(2).performClick()
        }
        assertEquals(listOf(0), picks)
    }

    @Test
    fun onlyAFewShortChoicesAreGrouped() {
        assertTrue(ShelfSegments.fits(listOf("On", "Off")))
        assertTrue(ShelfSegments.fits(listOf("OFF", "FAST", "SLOW", "AUTO")))
        assertFalse(ShelfSegments.fits(listOf("0 ms", "10 ms", "20 ms", "30 ms", "40 ms")))
        assertFalse(ShelfSegments.fits(listOf("Only")))
    }
}
