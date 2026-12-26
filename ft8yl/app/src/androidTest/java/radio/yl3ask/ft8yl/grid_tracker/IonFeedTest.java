package radio.yl3ask.ft8yl.grid_tracker;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import radio.yl3ask.ft8yl.map.AzimuthalMapView;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.propagation.*;

import static org.junit.Assert.*;

public class IonFeedTest {
    private static final long SLOT = 1797935400000L, MIN = 60000L, NOW = SLOT + 4 * MIN;
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static String snapshot(long stamp) {
        return "{\"time\":" + stamp + ",\"flux\":[[" + stamp / 1000 + ",81.9]],"
                + "\"regions\":[{\"lat\":54,\"lon\":14,\"fo\":6.8,\"m\":3.75}],"
                + "\"cells\":[{\"lat\":56,\"lon\":38,\"muf\":22}]}";
    }

    @Test public void mapRendersWithoutWaitingForEitherService() throws Exception {
        File dir = tmp.newFolder();
        CountDownLatch blocked = new CountDownLatch(2), release = new CountDownLatch(1);
        CountDownLatch local = new CountDownLatch(1), corrected = new CountDownLatch(1);
        Runnable waitForNetwork = () -> {
            blocked.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        };
        IonFeed feed = new IonFeed(dir, slot -> {
            waitForNetwork.run();
            return snapshot(slot);
        });
        SpaceWeather weather = new SpaceWeather(dir) {
            @Override boolean update() {
                waitForNetwork.run();
                return false;
            }
        };
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        android.content.Context context = runner.getTargetContext();
        MufOverlay[] overlay = new MufOverlay[1];
        runner.runOnMainSync(() -> {
            AzimuthalMapView view = new AzimuthalMapView(context, null) {
                @Override public void setLegend(int line, String text) {
                    super.setLegend(line, text);
                    if (line != 0 || text == null) return;
                    if (text.contains("120 assumed")) local.countDown();
                    if (text.contains("KC2G") && text.contains("GIRO")) corrected.countDown();
                }
            };
            view.setCenter(56.9375, 24.041667, "KO26aw");
            overlay[0] = new MufOverlay(context, view, feed, weather);
            overlay[0].setEnabled(true);
            overlay[0].start();
        });
        try {
            assertTrue(blocked.await(5, TimeUnit.SECONDS));
            assertTrue(local.await(15, TimeUnit.SECONDS));
            release.countDown();
            assertTrue(corrected.await(15, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            runner.runOnMainSync(overlay[0]::close);
        }
    }

    @Test public void reopenedMapShowsTheLastForecastAtOnce() throws Exception {
        File dir = tmp.newFolder();
        IonFeed feed = new IonFeed(dir, slot -> { throw new IOException("offline"); });
        SpaceWeather weather = new SpaceWeather(dir) {
            @Override boolean update() { return false; }
        };
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        android.content.Context context = runner.getTargetContext();
        CountDownLatch rendered = new CountDownLatch(1);
        MufOverlay[] overlay = new MufOverlay[1];
        String[] legend = new String[1];
        java.util.function.BiFunction<Double, CountDownLatch, AzimuthalMapView> open = (lon, shown) -> {
            AzimuthalMapView view = new AzimuthalMapView(context, null) {
                @Override public void setLegend(int line, String text) {
                    super.setLegend(line, text);
                    if (line != 0 || text == null) return;
                    legend[0] = text;
                    shown.countDown();
                }
            };
            view.setCenter(56.9375, lon, "KO26aw");
            overlay[0] = new MufOverlay(context, view, feed, weather);
            overlay[0].setEnabled(true);
            overlay[0].start();
            return view;
        };
        runner.runOnMainSync(() -> open.apply(24.041667, rendered));
        try {
            assertTrue(rendered.await(15, TimeUnit.SECONDS));
            runner.runOnMainSync(() -> {
                overlay[0].close();
                legend[0] = null;
                open.apply(24.041667, new CountDownLatch(1));
                assertNotNull("the last forecast shows before a new one is ready", legend[0]);
                overlay[0].close();
                legend[0] = null;
                open.apply(100.0, new CountDownLatch(1));
                assertNull("another grid must not show this one's forecast", legend[0]);
            });
        } finally {
            runner.runOnMainSync(overlay[0]::close);
        }
    }

    @Test public void anEmptyAnswerMeansTheSlotIsPending() throws Exception {
        java.net.HttpURLConnection empty = new java.net.HttpURLConnection(new java.net.URL("http://localhost/")) {
            @Override public void connect() {}
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public int getResponseCode() { return 204; }
            @Override public InputStream getInputStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
        };
        List<IonSnapshot> published = new ArrayList<>();
        new IonFeed(tmp.newFolder(), slot -> slot == SLOT ? SpaceWeather.download(empty, 100) : snapshot(slot))
                .update(NOW, published::add);
        assertEquals(1, published.size());
        assertEquals(SLOT - 10 * MIN, published.get(0).time);
    }

    @Test public void coldOutageAndCachedRestart() throws Exception {
        File dir = tmp.newFolder();
        List<IonSnapshot> published = new ArrayList<>();
        IonFeed.Source offline = slot -> { throw new IOException("offline"); };
        new IonFeed(dir, offline).update(NOW, published::add);
        assertTrue(published.isEmpty());
        assertEquals("assumed", IonSnapshot.EMPTY.sources(NOW, false));
        assertEquals("NOAA monthly", IonSnapshot.EMPTY.sources(NOW, true));

        IonFeed online = new IonFeed(dir, IonFeedTest::snapshot);
        online.update(NOW, published::add);
        assertEquals(1, published.size());
        published.clear();
        new IonFeed(dir, offline).update(NOW + 10 * MIN, published::add);
        assertEquals(1, published.size());
        IonSnapshot cached = published.get(0);
        assertTrue(cached.hasRegions(NOW));
        assertTrue(cached.hasEs(NOW));
        assertFalse(cached.hasEs(SLOT + 20 * MIN));
        // The model fades old corrections, so they stay in use for a day.
        assertTrue(cached.hasRegions(SLOT + 24 * 60 * MIN));
        assertFalse(cached.hasRegions(SLOT + 24 * 60 * MIN + 1));
        assertEquals("KC2G 10:30 UTC, GIRO 10:30 UTC", cached.sources(NOW, true));
        assertEquals("KC2G 13h ago, GIRO 13h ago", cached.sources(SLOT + 13 * 60 * MIN, true));
        assertTrue(cached.hasFlux(SLOT + 41 * MIN));
        assertFalse(cached.hasFlux(SLOT + 73 * 60 * MIN));
    }

    @Test public void fallbackStopsAtFirstGoodSlotAndNeverCachesGarbage() throws Exception {
        File dir = tmp.newFolder();
        List<Long> requests = new ArrayList<>();
        List<IonSnapshot> published = new ArrayList<>();
        IonFeed feed = new IonFeed(dir, slot -> {
            requests.add(slot);
            if (slot == SLOT) throw new FileNotFoundException();
            if (slot == SLOT - 10 * MIN) return "<html>error</html>";
            return snapshot(slot);
        });
        feed.update(NOW, published::add);
        assertEquals(3, requests.size());
        assertEquals(SLOT - 20 * MIN, published.get(0).time);
        published.clear();
        new IonFeed(dir, slot -> snapshot(SLOT + 10 * MIN)).update(NOW, published::add);
        assertEquals(1, published.size());
        assertEquals(SLOT - 20 * MIN, published.get(0).time);
    }

    @Test public void sameSlotReusesCacheAndLaterOutageKeepsLastGoodData() throws Exception {
        File dir = tmp.newFolder();
        List<Long> requests = new ArrayList<>();
        List<IonSnapshot> published = new ArrayList<>();
        IonFeed feed = new IonFeed(dir, slot -> {
            requests.add(slot);
            if (slot > SLOT) throw new IOException("offline");
            return snapshot(slot);
        });
        feed.update(NOW, published::add);
        feed.update(NOW + 5 * MIN, published::add);
        assertEquals(1, requests.size());
        feed.update(NOW + 10 * MIN, published::add);
        assertEquals(2, requests.size());
        assertSame(published.get(0), published.get(2));
        assertEquals(81.9, published.get(2).flux, 0.001);
    }

    @Test public void fluxCanArriveJustAfterSlotButNotInTheFuture() {
        String data = snapshot(SLOT).replace("81.9]", "82.2],[" + (SLOT / 1000 + 2) + ",81.9]");
        assertEquals(82.2, IonSnapshot.parse(data, SLOT).flux, 0.001);
        assertEquals(81.9, IonSnapshot.parse(data, NOW).flux, 0.001);
    }

    @Test public void partialInputsAreIndependent() {
        String data = snapshot(SLOT).replace("81.9", "700").replace("6.8", "-1")
                .replace("{\"time\"", "{\"f2\":{\"time\":" + SLOT + ",\"cover\":[1]},\"time\"");
        IonSnapshot value = IonSnapshot.parse(data, NOW);
        assertFalse(value.hasFlux(NOW));
        assertFalse(value.hasRegions(NOW));
        assertFalse(value.hasF2(NOW));
        assertTrue(value.hasEs(NOW));
        assertSame(IonSnapshot.EMPTY, IonSnapshot.parse(snapshot(SLOT), SLOT - 1));
        assertSame(IonSnapshot.EMPTY, IonSnapshot.parse(snapshot(SLOT), SLOT + 73 * 60 * MIN));
    }

    @Test public void matchesPropotrackWasm() throws Exception {
        // Engine.assimilate at f8524d7, GloTEC 25 minutes behind the slot.
        StringBuilder fo = new StringBuilder(), cover = new StringBuilder();
        for (int i = 0; i < 37 * 72; i++) {
            if (i > 0) { fo.append(','); cover.append(','); }
            fo.append(400 + i % 8 * 50);
            cover.append(i % 5 * 5);
        }
        String text = snapshot(SLOT).replace("3.75}", "3.75},{\"lat\":60,\"lon\":24,\"fo\":7}")
                .replace("{\"time\"", "{\"f2\":{\"time\":" + (SLOT - 25 * MIN)
                        + ",\"fo\":[" + fo + "],\"cover\":[" + cover + "]},\"time\"");
        IonSnapshot data = IonSnapshot.parse(text, NOW);
        assertTrue(data.hasF2(NOW));
        android.content.res.AssetManager assets =
                InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
        try (InputStream a = assets.open("ccir.bin"); InputStream b = assets.open("modip.bin");
             InputStream d = assets.open("p1239.bin")) {
            Ionosphere ion = Ionosphere.corrected(Ccir.read(a), Modip.read(b), new MufDeciles(d),
                    new SolarIndex(data.flux), 12, NOW, SLOT, data.f2Time, data.fo, data.coverage, data.regions);
            double[][] expected = {{55,15,7.3187952,3.6385894}, {60,25,5.9470167,3.5629857},
                    {40,-180,3.222832,2.9683537}, {40,180,3.222832,2.9683537}, {0,0,7.1472135,2.5675147}};
            for (double[] p : expected) {
                assertEquals(p[2], ion.foF2(p[0], p[1]), 1e-5);
                assertEquals(p[3], ion.m3000(p[0], p[1]), 1e-5);
            }
        }
        AzimuthalProjection home = new AzimuthalProjection(56.9375, 24.041667);
        double[] end = new double[2];
        assertTrue(home.inverse(1800, 0, end));
        assertEquals(21.52948164, data.es.estimate(home, end[0], end[1]), 1e-5);
        assertTrue(Double.isNaN(data.es.estimate(home, 0, 0)));
        assertTrue(Double.isNaN(data.es.estimate(home, 60, 26)));
    }
}
