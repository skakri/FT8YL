package radio.yl3ask.ft8yl.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import radio.yl3ask.ft8yl.BandSelection
import radio.yl3ask.ft8yl.R
import radio.yl3ask.ft8yl.database.OperationBand

class OperatingChipsTest {
    private val rows = listOf(OperationBand.Band(7_074_000, "40m"), OperationBand.Band(14_074_000, "20m"))

    private fun state(confirmed: Long) =
        BandSelection.State(rows = rows, confirmedHz = confirmed, pendingHz = 0, generation = 0, ft4 = false)

    @Test
    fun modeLabelNamesTheOperatingMode() {
        assertEquals("MGM FT8", OperatingChips.modeLabel(phone = false, ft4 = false))
        assertEquals("MGM FT4", OperatingChips.modeLabel(phone = false, ft4 = true))
        assertEquals("Phone", OperatingChips.modeLabel(phone = true, ft4 = true))
    }

    @Test
    fun bandLabelIsTheShownRowsWavelength() {
        assertEquals("20m", OperatingChips.bandLabel(state(14_074_000)))
    }

    @Test
    fun bandLabelOffTheListIsGeneric() {
        assertEquals("Band", OperatingChips.bandLabel(state(7_100_000)))
    }

    @Test
    fun setupLabelFollowsSplit() {
        assertEquals("Split", OperatingChips.setupLabel(split = true))
        assertEquals("Simplex", OperatingChips.setupLabel(split = false))
    }

    @Test
    fun hintsOffTheWaterfallDoNotMentionIt() {
        for (phone in listOf(false, true)) {
            for (audio in listOf(false, true)) {
                assertEquals(R.string.spectrum_vfo_plain, OperatingChips.idleHint(waterfall = false, phone, audio))
            }
        }
        assertEquals(R.string.spectrum_vfo_step_plain, OperatingChips.stepHint(waterfall = false))
    }

    @Test
    fun hintsOnTheWaterfallExplainIt() {
        assertEquals(
            R.string.spectrum_vfo_idle,
            OperatingChips.idleHint(waterfall = true, phone = false, audio = false)
        )
        assertEquals(
            R.string.spectrum_vfo_phone,
            OperatingChips.idleHint(waterfall = true, phone = true, audio = false)
        )
        assertEquals(R.string.spectrum_vfo_audio, OperatingChips.idleHint(waterfall = true, phone = true, audio = true))
        assertEquals(R.string.spectrum_vfo_step, OperatingChips.stepHint(waterfall = true))
    }
}
