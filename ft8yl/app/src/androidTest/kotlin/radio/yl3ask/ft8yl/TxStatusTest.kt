package radio.yl3ask.ft8yl

import org.junit.Assert.assertEquals
import org.junit.Test

class TxStatusTest {
    @Test
    fun ofMapsEachState() {
        assertEquals(TxStatus.OFF, TxStatus.of(false, false, false))
        assertEquals(TxStatus.ENABLED, TxStatus.of(false, true, false))
        assertEquals(TxStatus.TRANSMITTING, TxStatus.of(false, true, true))
        assertEquals(TxStatus.TRANSMITTING, TxStatus.of(false, false, true))
    }

    @Test
    fun nullTransmitterIsOff() {
        assertEquals(TxStatus.OFF, TxStatus.of(false, null, null))
    }

    @Test
    fun phoneModeIsUnavailable() {
        assertEquals(TxStatus.UNAVAILABLE, TxStatus.of(true, true, true))
    }
}
