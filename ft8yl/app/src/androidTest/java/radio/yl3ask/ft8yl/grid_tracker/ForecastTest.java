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
    private static String forecastJson() {
        StringBuilder json = new StringBuilder("{\"Observation Time\":\"2026-12-15T05:40:00Z\","
                + "\"Forecast Time\":\"2026-12-15T06:10:00Z\",\"coordinates\":[");
        for (int lon = 0; lon < 360; lon++) {
            for (int lat = -90; lat <= 90; lat++) {
                if (lon != 0 || lat != -90) json.append(',');
                json.append('[').append(lon).append(',').append(lat).append(',')
                        .append(lon == 359 && lat == 60 ? 40 : 0).append(']');
            }
        }
        return json.append("]}").toString();
    }

    @Test public void longForecastLeadStillExpiresFromObservation() {
        // NOAA OVATION on Dec 22 had an 83-minute lead.
        String text = forecastJson().replace("06:10:00", "07:03:00");
        AuroraForecast model = AuroraForecast.parse(text, NOW);
        assertNotNull(model);
        assertEquals(Instant.parse("2026-12-15T07:10:00Z").toEpochMilli(), model.expires);
        assertNull(AuroraForecast.parse(text, model.expires));
        assertNull(AuroraForecast.parse(text.replace("07:03:00", "05:39:00"), NOW));
    }

    @Test public void auroraCoordinatesWrapAndExpire() {
        String text = forecastJson();
        AuroraForecast model = AuroraForecast.parse(text, NOW);
        assertNotNull(model);
        assertEquals(40, model.intensity(60, -1), 0);
        assertEquals(10, model.intensity(59.5, -0.5), 0);
        assertEquals(0, model.intensity(-90, -180), 0);
        assertEquals(0, model.intensity(90, 180), 0);
        int[] pixels = model.render(new AzimuthalProjection(60, -1), 5);
        assertTrue((pixels[12] >>> 24) > 0);
        assertEquals(0, pixels[0]);
        assertNull(AuroraForecast.parse(text, model.expires));
        assertNull(AuroraForecast.parse(text, NOW - 600000));
        assertNull(AuroraForecast.parse(text.substring(0, text.length() - 15), NOW));
        assertNull(AuroraForecast.parse(text.replace("[0,-90,0]", "[0,-89,0]"), NOW));
    }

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
            long start = System.nanoTime();
            MufShade.compute(p, conditions, 7.074, 320, map, -16000, 16000, 100);
            long serial = System.nanoTime() - start;
            int[] parallel = new int[map.length];
            try (MufShade.Renderer renderer = new MufShade.Renderer(3)) {
                start = System.nanoTime();
                renderer.render(p, conditions, 7.074, 320, 320, parallel, -16000, 16000, 100);
                long elapsed = System.nanoTime() - start;
                android.util.Log.i("ForecastTest", "serial_ms=" + serial / 1000000
                        + " parallel_ms=" + elapsed / 1000000);
                assertArrayEquals(map, parallel);

                MufShade.Window portrait = new MufShade.Window(0, 0, 14800, 32000, 320);
                assertEquals(150, portrait.width);
                assertEquals(320, portrait.height);
                int[] crop = new int[portrait.width * portrait.height];
                start = System.nanoTime();
                renderer.render(p, conditions, 7.074, portrait.width, portrait.height, crop,
                        portrait.left, portrait.top, portrait.cell);
                android.util.Log.i("ForecastTest", "portrait_ms=" + (System.nanoTime() - start) / 1000000);
                for (int row = 0; row < portrait.height; row++)
                    for (int col = 0; col < portrait.width; col++)
                        assertEquals(map[row * 320 + col + 85], crop[row * portrait.width + col]);
            }
            int[] pixel = new int[1];
            MufShade.compute(p, conditions, 7.074, 1, pixel, -2955, -945, 10);
            assertNotEquals(0, pixel[0]);
            assertEquals(pixel[0], map[169 * 320 + 130]);
            assertEquals(0, map[0]);
        }
    }
}
