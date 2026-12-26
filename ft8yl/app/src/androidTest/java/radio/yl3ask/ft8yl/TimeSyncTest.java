package radio.yl3ask.ft8yl;

import android.location.Location;
import org.junit.Test;
import static org.junit.Assert.*;

public class TimeSyncTest {
    @Test public void gpsTimeAccountsForAgeOfFixWithoutUsingWallClock() {
        Location fix = new Location("gps");
        assertEquals(-1L, TimeSync.gpsUtcMillis(fix, 1000000));
        fix.setTime(1700000000000L);
        fix.setElapsedRealtimeNanos(1000000000L);
        assertEquals(1700000000123L, TimeSync.gpsUtcMillis(fix, 1123999999L));
    }

    private static String text(int id) { return GeneralVariables.getStringFromResource(id); }

    @Test public void theCheckAtStartOnlySpeaksUpWithoutGps() {
        assertNull(TimeSync.notice(TimeSync.Source.GPS, 1500, false));
        assertNull(TimeSync.notice(TimeSync.Source.GPRMC, 20, false));
        assertEquals(text(R.string.time_sync_no_gps), TimeSync.notice(TimeSync.Source.NETWORK, 20, false));
        assertEquals(text(R.string.time_sync_none), TimeSync.notice(TimeSync.Source.NONE, 0, false));
    }

    @Test public void aSyncAskedForAlwaysReportsItsResult() {
        assertEquals("Clock set from GPS, corrected by +12 ms", TimeSync.notice(TimeSync.Source.GPS, 12, true));
        assertEquals("Clock set from network time, corrected by -340 ms",
                TimeSync.notice(TimeSync.Source.NETWORK, -340, true));
        assertEquals(text(R.string.time_sync_none), TimeSync.notice(TimeSync.Source.NONE, 0, true));
    }
}
