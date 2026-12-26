package radio.yl3ask.ft8yl

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import radio.yl3ask.ft8yl.log.QSLRecordStr

class MapFocusTest {
    private val focus = MapFocus()

    private fun title(view: MapView) = mapViewTitle(InstrumentationRegistry.getInstrumentation().targetContext, view)

    @Test
    fun startsLiveAndReturnsToLive() {
        assertEquals(MapView.Live, focus.state.value)
        focus.showLogs("YL3", 1)
        assertEquals(MapView.Logs("YL3", 1), focus.state.value)
        focus.showLive()
        assertEquals(MapView.Live, focus.state.value)
    }

    @Test
    fun aContactReplacesAQuery() {
        val record = QSLRecordStr()
        focus.showLogs("YL3", 0)
        focus.showContact(record)
        assertSame(record, (focus.state.value as MapView.Contact).record)
    }

    @Test
    fun titles() {
        assertNull(title(MapView.Live))
        assertEquals("All logged contacts", title(MapView.Logs("", 0)))
        assertEquals("Logs: \"YL3\"", title(MapView.Logs("YL3", 0)))
        assertEquals("Logs: \"YL3\", confirmed only", title(MapView.Logs("YL3", 1)))
        assertEquals("All logged contacts, unconfirmed only", title(MapView.Logs("", 2)))
        val record = QSLRecordStr().apply { call = "YL3XYZ" }
        assertEquals("YL3XYZ", title(MapView.Contact(record)))
    }
}
