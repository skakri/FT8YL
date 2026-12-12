package radio.yl3ask.ft8yl.grid_tracker;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.map.AzimuthalMapView;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.propagation.Ccir;
import radio.yl3ask.ft8yl.propagation.Drap;
import radio.yl3ask.ft8yl.propagation.Ionosphere;
import radio.yl3ask.ft8yl.propagation.Modip;
import radio.yl3ask.ft8yl.propagation.MufShade;
import radio.yl3ask.ft8yl.propagation.PathMuf;
import radio.yl3ask.ft8yl.propagation.SolarIndex;

/**
 * The MUF overlay on the tracker map: where the dial frequency is usable from our grid, by the
 * CCIR median ionosphere for this month and solar flux, with daytime D layer absorption estimated
 * and flare/proton absorption from NOAA's D-RAP. Downloads (NOAA SWPC only, nothing about the
 * user is sent): the predicted solar cycle once a day, D-RAP every 10 minutes while shown.
 */
final class MufOverlay {
    private static final String CYCLE_URL = "https://services.swpc.noaa.gov/json/solar-cycle/predicted-solar-cycle.json";
    private static final String DRAP_URL = "https://services.swpc.noaa.gov/text/drap_global_frequencies.txt";
    private static final long CYCLE_MAX_AGE_MS = 24 * 3600_000L, DRAP_MAX_AGE_MS = 10 * 60_000L;
    /** D-RAP older than this says nothing about now; it is left out. */
    private static final long DRAP_STALE_MS = 3600_000L;
    private static final long REFRESH_MS = 5 * 60_000L;
    /** F10.7 when no forecast has ever been fetched. */
    private static final double DEFAULT_F107 = 120;
    private static final int SIZE = 160;

    private final Context context;
    private final AzimuthalMapView view;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "muf-overlay"));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::refresh;
    private boolean enabled = true, started;
    private Ccir ccir;
    private Modip modip;

    MufOverlay(Context context, AzimuthalMapView view) {
        this.context = context.getApplicationContext();
        this.view = view;
        view.setOnViewportSettled(this::refresh);
    }

    boolean isEnabled() {
        return enabled;
    }

    void setEnabled(boolean on) {
        enabled = on;
        refresh();
    }

    /** While the tracker is on screen. */
    void start() {
        started = true;
        refresh();
    }

    void stop() {
        started = false;
        main.removeCallbacks(tick);
    }

    /** Recomputes now (band or centre changed) and again every few minutes. */
    void refresh() {
        main.removeCallbacks(tick);
        if (!enabled) {
            view.setCellLayer(null, 0, null, 0, 0, 0);
            view.setLegend(0, null);
            return;
        }
        if (!started) return;
        AzimuthalProjection projection = view.getProjection();
        float[] window = view.visibleKm(); // only what is on screen, so zooming in keeps it sharp
        double mhz = GeneralVariables.band / 1e6;
        if (projection != null && window != null && mhz > 0) worker.execute(() -> compute(projection, window, mhz));
        main.postDelayed(tick, REFRESH_MS);
    }

    private void compute(AzimuthalProjection projection, float[] window, double mhz) {
        try {
            if (ccir == null) {
                try (InputStream in = context.getAssets().open("ccir.bin")) { ccir = Ccir.read(in); }
                try (InputStream in = context.getAssets().open("modip.bin")) { modip = Modip.read(in); }
            }
            long now = System.currentTimeMillis();
            Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            utc.setTimeInMillis(now);
            int month = utc.get(Calendar.MONTH) + 1;
            double hours = utc.get(Calendar.HOUR_OF_DAY) + utc.get(Calendar.MINUTE) / 60.0;

            String cycle = cached("swpc-predicted-solar-cycle.json", CYCLE_URL, CYCLE_MAX_AGE_MS, Long.MAX_VALUE);
            Double f107 = cycle == null ? null : SolarIndex.predictedF107(cycle, utc.get(Calendar.YEAR), month);
            SolarIndex sun = new SolarIndex(f107 == null ? DEFAULT_F107 : f107);
            String drapText = cached("swpc-drap.txt", DRAP_URL, DRAP_MAX_AGE_MS, DRAP_STALE_MS);
            Drap drap = drapText == null ? null : Drap.parse(drapText);

            PathMuf.Conditions conditions = new PathMuf.Conditions(
                    new Ionosphere(ccir, modip, sun, month, hours), drap, sun.r12, now);
            int[] argb = new int[SIZE * SIZE];
            float cellKm = window[2] / SIZE;
            MufShade.compute(projection, conditions, mhz, SIZE, argb, window[0], window[1], cellKm);
            String legend = String.format(Locale.US, "%.3f MHz: green open, amber marginal (median model). SFI %.0f%s, %s",
                    mhz, sun.f107, f107 == null ? " assumed" : "",
                    drap == null ? "no D-RAP" : "D-RAP " + drap.validAt);
            main.post(() -> {
                if (!enabled || view.getProjection() != projection) return;
                view.setCellLayer(argb, SIZE, projection, window[0], window[1], cellKm);
                view.setLegend(0, legend);
            });
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("MufOverlay", "MUF overlay failed", e);
            main.post(() -> view.setLegend(0, "MUF overlay unavailable: " + e.getMessage()));
        }
    }

    /**
     * The text at {@code url}, from a cache file younger than {@code maxAgeMs}, else downloaded;
     * if the download fails, the cached copy if younger than {@code staleMs}, else null.
     */
    private String cached(String name, String url, long maxAgeMs, long staleMs) {
        File file = new File(context.getCacheDir(), name);
        long age = System.currentTimeMillis() - file.lastModified();
        if (file.exists() && age < maxAgeMs) return read(file);
        try {
            String text = download(url);
            java.nio.file.Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
            return text;
        } catch (IOException e) {
            android.util.Log.i("MufOverlay", "Could not fetch " + url + ": " + e.getMessage());
            return file.exists() && age < staleMs ? read(file) : null;
        }
    }

    private static String read(File file) {
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static String download(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setRequestProperty("User-Agent", "FT8YL");
        try (InputStream in = connection.getInputStream()) {
            if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            connection.disconnect();
        }
    }
}
