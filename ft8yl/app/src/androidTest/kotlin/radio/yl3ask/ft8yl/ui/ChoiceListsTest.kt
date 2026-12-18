package radio.yl3ask.ft8yl.ui

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceListsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun watchdogStopsAtThirtyMinutes() {
        val watchdog = IntChoiceAdapter.supervision(context)
        val minute = 60_000
        assertEquals(
            listOf(0, 5, 10, 15, 20, 25, 30).map { it * minute },
            (0 until watchdog.count).map { watchdog.getValue(it) }
        )
        assertEquals("Ignore", watchdog.label(0))
        assertEquals("15 min", watchdog.label(3))
        assertEquals(3, IntChoiceAdapter.supervisionPosition(15 * minute))
        assertEquals(6, IntChoiceAdapter.supervisionPosition(95 * minute))
    }
}
