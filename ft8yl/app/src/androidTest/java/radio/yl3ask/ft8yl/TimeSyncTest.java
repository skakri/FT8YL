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
}
