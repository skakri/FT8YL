package radio.yl3ask.ft8yl.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import radio.yl3ask.ft8yl.R

class TxShelfTextTest {
    @Test
    fun toggleLabelOffersStopWhileArmed() {
        assertEquals(R.string.calling_stop_tx, TxShelfText.toggleLabel(armed = true))
        assertEquals(R.string.calling_enable_tx, TxShelfText.toggleLabel(armed = false))
    }

    @Test
    fun watchdogShowsTimeLeftWhileArmed() {
        assertEquals("4:12 left", TxShelfText.watchdog(limitMs = 300_000, usedMs = 48_000, armed = true))
        assertEquals("0:00 left", TxShelfText.watchdog(limitMs = 300_000, usedMs = 400_000, armed = true))
    }

    @Test
    fun watchdogHiddenWhenOffOrUnarmed() {
        assertNull(TxShelfText.watchdog(limitMs = 0, usedMs = 0, armed = true))
        assertNull(TxShelfText.watchdog(limitMs = 300_000, usedMs = 0, armed = false))
    }

    @Test
    fun targetShowsCallsignOrCq() {
        assertEquals("DL1ABC", TxShelfText.target("dl1abc", ""))
        assertEquals("CQ DX", TxShelfText.target("CQ", "DX"))
        assertEquals("CQ", TxShelfText.target(null, ""))
        assertEquals("CQ", TxShelfText.target("", ""))
    }

    @Test
    fun sequenceLabelNamesTheMessageOrFreeText() {
        assertEquals("TX3", TxShelfText.sequenceLabel(order = 3, freeText = false))
        assertEquals("Free text", TxShelfText.sequenceLabel(order = 3, freeText = true))
    }

    @Test
    fun audioLabelShowsTheToneInWholeHertz() {
        assertEquals("Audio 1500 Hz", TxShelfText.audioLabel(1500f))
        assertEquals("Audio 1235 Hz", TxShelfText.audioLabel(1234.6f))
    }

    @Test
    fun autoLabelSaysOnOrOff() {
        assertEquals("Auto on", TxShelfText.autoLabel(true))
        assertEquals("Auto off", TxShelfText.autoLabel(false))
    }
}
