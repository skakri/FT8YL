package radio.yl3ask.ft8yl.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import radio.yl3ask.ft8yl.R

class TxShelfTextTest {
    @Test
    fun toggleLabelOffersStopWhileArmed() {
        assertEquals(R.string.calling_stop_tx, TxShelfText.toggleLabel(armed = true))
        assertEquals(R.string.calling_enable_tx, TxShelfText.toggleLabel(armed = false))
    }

    @Test
    fun watchdogCountsStartedSeconds() {
        assertEquals("4:12", TxShelfText.watchdog(252_000))
        assertEquals("0:01", TxShelfText.watchdog(1))
        assertEquals("0:00", TxShelfText.watchdog(0))
        assertEquals("0:00", TxShelfText.watchdog(-5))
    }

    @Test
    fun targetShowsCallsignOrCq() {
        assertEquals("DL1ABC", TxShelfText.target("dl1abc", ""))
        assertEquals("CQ DX", TxShelfText.target("CQ", "DX"))
        assertEquals("CQ", TxShelfText.target(null, ""))
        assertEquals("CQ", TxShelfText.target("", ""))
    }

    @Test
    fun aCallsignHasALetterAndADigit() {
        for (call in listOf("DL1ABC", "K1A", "PJ4/K1ABC", "R1ABC/P", "YL2026XMAS")) {
            assertTrue(call, TxShelfText.isCallsign(call))
        }
        for (text in listOf("", "C", "CQ", "CQ DX", "K1", "ABC", "123", "/1A/", "DL1ABC DK1AB", "DL1ABCDEFGHI")) {
            assertFalse(text, TxShelfText.isCallsign(text))
        }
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
        assertEquals("Hunt on", TxShelfText.huntLabel(true, false))
        assertEquals("Hunt off", TxShelfText.huntLabel(false, false))
        assertEquals("Contest", TxShelfText.huntLabel(true, true))
    }

    @Test
    fun stopShownOnlyEverStops() {
        assertEquals(
            TxShelfText.Toggle.STOP,
            TxShelfText.toggleAction(shownArmed = true, armed = true, sinceStopMs = 10_000)
        )
        // Already stopped (watchdog, or a second tap): a Stop press must not turn TX back on.
        assertEquals(
            TxShelfText.Toggle.NONE,
            TxShelfText.toggleAction(shownArmed = true, armed = false, sinceStopMs = 10_000)
        )
    }

    @Test
    fun enableShownWaitsAfterAStop() {
        assertEquals(
            TxShelfText.Toggle.NONE,
            TxShelfText.toggleAction(shownArmed = false, armed = false, sinceStopMs = 200)
        )
        assertEquals(
            TxShelfText.Toggle.ENABLE,
            TxShelfText.toggleAction(shownArmed = false, armed = false, sinceStopMs = 600)
        )
        assertEquals(
            TxShelfText.Toggle.NONE,
            TxShelfText.toggleAction(shownArmed = false, armed = true, sinceStopMs = 10_000)
        )
    }
}
