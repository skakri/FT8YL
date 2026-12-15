package radio.yl3ask.ft8yl.grid_tracker;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.time.Instant;
import java.io.InputStream;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.propagation.*;

import static org.junit.Assert.*;

public class ForecastTest {
    private static final long NOW = Instant.parse("2026-12-15T05:45:00Z").toEpochMilli();

    @Test public void onlyRecentObservedKpReachesTheModel() {
        String rows = "[{\"time_tag\":\"2026-12-15T03:00:00\",\"Kp\":5.67,\"station_count\":8},"
                + "{\"time_tag\":\"2026-12-15T06:00:00\",\"Kp\":9,\"station_count\":8},"
                + "{\"time_tag\":\"2026-12-15T04:00:00\",\"Kp\":1,\"station_count\":0},"
                + "{\"time_tag\":\"2026-12-15T00:00:00\",\"Kp\":2,\"station_count\":8}]";
        SpaceWeather.Kp kp = SpaceWeather.parseKp(rows, NOW);
        assertEquals(5.67, kp.value, 1e-6);
        assertEquals(3, kp.hour);
        assertNull(SpaceWeather.parseKp(rows, NOW + 86400000));
        assertNull(SpaceWeather.parseKp("bad data", NOW));
    }

    @Test public void detailedRasterUsesSamePathAtSamePoint() throws Exception {
        android.content.res.AssetManager assets =
                InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        try (InputStream a = assets.open("ccir.bin"); InputStream b = assets.open("modip.bin");
             InputStream d = assets.open("p1239.bin")) {
            SolarIndex sun = new SolarIndex(121);
            Ionosphere ion = new Ionosphere(Ccir.read(a), Modip.read(b), new MufDeciles(d), sun, 12, 5.75);
            PathMuf.Conditions conditions = new PathMuf.Conditions(ion, null, sun.r12, NOW, 2);
            AzimuthalProjection p = new AzimuthalProjection(56.9375, 24.041667);
            int[] map = new int[320 * 320];
            MufShade.compute(p, conditions, 7.074, 320, map, -16000, 16000, 100);
            int[] pixel = new int[1];
            MufShade.compute(p, conditions, 7.074, 1, pixel, -2955, -945, 10);
            assertNotEquals(0, pixel[0]);
            assertEquals(pixel[0], map[169 * 320 + 130]);
            assertEquals(0, map[0]);
        }
    }
}
