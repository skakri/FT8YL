package radio.yl3ask.ft8yl;

import org.junit.Test;
import static org.junit.Assert.*;
import static radio.yl3ask.ft8yl.ListeningTimeout.State.*;

public class ListeningTimeoutTest {
    private final ListeningTimeout timer = new ListeningTimeout();
    private static final long M = 60_000;
    @Test public void overnightSettingExpiresWithSession() {
        timer.setOvernight(true);
        assertEquals(NONE, timer.tick(0, true, false));
        assertEquals(NONE, timer.tick(480*M, true, false));
        assertEquals(LOW, timer.tick(481*M, true, true));
        timer.setOvernight(false);
        assertEquals(STOP, timer.tick(486*M, true, true));
        assertFalse(new ListeningTimeout().overnight());
    }
    @Test public void warningAndGrace() {
        assertEquals(NONE, timer.tick(0, true, false));
        assertEquals(ASK, timer.tick(30*M, true, false));
        assertEquals(ASK, timer.tick(35*M-1, true, false));
        assertEquals(STOP, timer.tick(35*M, true, false));
    }
    @Test public void continuedSessionStillProtectsBattery() {
        timer.tick(0, true, false);
        timer.tick(30*M, true, false);
        assertTrue(timer.respond(true));
        assertEquals(NONE, timer.tick(90*M, true, false));
        assertEquals(LOW, timer.tick(91*M, true, true));
        assertFalse(timer.respond(true));
        assertEquals(STOP, timer.tick(96*M, true, true));
    }
    @Test public void returningAndChargingCancelWarnings() {
        timer.tick(0, true, false);
        timer.tick(30*M, true, false);
        assertTrue(timer.respond(false));
        assertEquals(NONE, timer.tick(31*M, true, false));
        assertEquals(ASK, timer.tick(61*M, true, false));
        assertEquals(NONE, timer.tick(62*M, false, false));
        assertEquals(LOW, timer.tick(63*M, true, true));
        assertEquals(NONE, timer.tick(64*M, true, false));
    }
}
