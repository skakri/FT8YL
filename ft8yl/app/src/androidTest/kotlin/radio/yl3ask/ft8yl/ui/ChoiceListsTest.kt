package radio.yl3ask.ft8yl.ui

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceListsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun watchdogOffersOneToFifteenMinutesAndNoOff() {
        val watchdog = IntChoiceAdapter.supervision(context)
        val minute = 60_000
        assertEquals(
            listOf(1, 2, 3, 5, 10, 15).map { it * minute },
            (0 until watchdog.count).map { watchdog.getValue(it) }
        )
        assertEquals("1 min", watchdog.label(0))
        assertEquals("15 min", watchdog.label(5))
    }
}
