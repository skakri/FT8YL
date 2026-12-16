package radio.yl3ask.ft8yl.settings

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LayoutStateTest {
    @Test
    fun aNewSessionReadsTheLayoutTheLastOneLeft() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("layout_state_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val first = LayoutState(prefs)
        assertNull(first.pane("decode.waterfall.portrait"))
        first.setFraction("decode.waterfall.portrait", 0.3f)
        first.setOpen("decode.waterfall.portrait", false)
        first.setOpen("tracker.messages.landscape", true)
        assertEquals(PaneLayout(false, 0.3f), first.panes.value["decode.waterfall.portrait"])

        val next = LayoutState(prefs)
        assertEquals(PaneLayout(false, 0.3f), next.pane("decode.waterfall.portrait"))
        assertEquals(PaneLayout(true, 0f), next.pane("tracker.messages.landscape"))
        prefs.edit().clear().commit()
    }

    @Test
    fun tabDropRoundTripsAndClamps() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("layout_state_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        assertEquals(0.5f, LayoutState(prefs).tabDrop.value)
        LayoutState(prefs).setTabDrop(0.2f)
        val next = LayoutState(prefs)
        assertEquals(0.2f, next.tabDrop.value)
        next.setTabDrop(1.7f)
        assertEquals(1f, next.tabDrop.value)
        prefs.edit().clear().commit()
    }
}
