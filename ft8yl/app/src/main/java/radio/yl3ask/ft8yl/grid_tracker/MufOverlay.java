package radio.yl3ask.ft8yl.grid_tracker;

import radio.yl3ask.ft8yl.RadioState;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import radio.yl3ask.ft8yl.map.AzimuthalMapView;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.propagation.Ccir;
import radio.yl3ask.ft8yl.propagation.Drap;
import radio.yl3ask.ft8yl.propagation.Ionosphere;
import radio.yl3ask.ft8yl.propagation.Modip;
import radio.yl3ask.ft8yl.propagation.MufDeciles;
import radio.yl3ask.ft8yl.propagation.MufShade;
import radio.yl3ask.ft8yl.propagation.PathMuf;
import radio.yl3ask.ft8yl.propagation.SolarIndex;

/**
 * The MUF overlay on the tracker map: where the dial frequency is usable from our grid, by the
 * CCIR median ionosphere for this month and solar flux, with daytime D layer absorption estimated
 * and flare/proton absorption from NOAA's D-RAP. Kp moderates support on disturbed paths.
 */
final class MufOverlay {
    private static final long REFRESH_MS = 5 * 60_000L;
    /** F10.7 when no forecast has ever been fetched. */
    private static final double DEFAULT_F107 = 120;
    private static final int SIZE = 256, DETAIL_SIZE = 320;

    private final Context context;
    private final AzimuthalMapView view;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "muf-overlay"));
    // Leave CPU time for the UI, radio and decoder even on high-core-count phones.
    private final MufShade.Renderer raster = new MufShade.Renderer(
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private final SpaceWeather weather;
    private final Runnable tick = this::poll;
    private boolean enabled, started; // Wait for the saved preference before contacting NOAA.
    private Future<?> rendering, fetching, refinement;
    private PathMuf.Conditions displayedConditions;
    private AzimuthalProjection displayedProjection, requestedProjection;
    private long detailGeneration;
    private float[] detailWindow;
    private long generation, displayedHz;
    private Ionosphere ionosphere;
    private long modelTime;
    private double modelFlux;
    private Ccir ccir;
    private Modip modip;
    private MufDeciles deciles;

    MufOverlay(Context context, AzimuthalMapView view) {
        this.context = context.getApplicationContext();
        this.view = view;
        weather = new SpaceWeather(context.getCacheDir());
        view.setOnViewportSettled(this::refine);
    }

    boolean isEnabled() {
        return enabled;
    }

    void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        if (on) poll();
        else {
            cancel();
            clear();
        }
    }

    void start() {
        started = true;
        poll();
    }

    void stop() {
        started = false;
        cancel();
    }

    void close() {
        stop();
        view.setOnViewportSettled(null);
        downloads.shutdownNow();
        worker.shutdownNow();
        raster.close();
    }

    private void cancel() {
        generation++;
        cancelDetail();
        main.removeCallbacks(tick);
        if (rendering != null) rendering.cancel(true);
        if (fetching != null) fetching.cancel(true);
    }

    private void clear() {
        cancelDetail();
        displayedConditions = null;
        displayedProjection = null;
        view.setForecast(null, 0, null);
        view.setLegend(0, null);
        displayedHz = 0;
    }

    // Panning and tuning must neither postpone the next weather check nor wait for a download.
    private void poll() {
        if (!started || !enabled) return;
        refresh();
        if (fetching == null || fetching.isDone()) {
            fetching = downloads.submit(() -> {
                if (weather.update()) main.post(this::refresh);
            });
        }
        main.removeCallbacks(tick);
        main.postDelayed(tick, REFRESH_MS);
    }

    void refresh() {
        if (!enabled || !started) return;
        long request = ++generation;
        if (rendering != null) rendering.cancel(true);
        long hz = RadioState.current().band;
        if (displayedHz != 0 && displayedHz != hz) clear();
        AzimuthalProjection projection = view.getProjection();
        if (projection == null || hz <= 0) return;
        cancelDetail();
        requestedProjection = projection;
        rendering = worker.submit(() -> compute(request, projection, hz));
    }

    private boolean current(long request, AzimuthalProjection projection, long hz) {
        return request == generation && started && enabled && view.getProjection() == projection
                && RadioState.current().band == hz;
    }

    private void cancelDetail() {
        detailGeneration++;
        if (refinement != null) refinement.cancel(true);
        detailWindow = null;
    }

    // Dragging never cancels the global forecast. Refine only when the view needs more detail.
    private void refine() {
        if (!started || !enabled) return;
        AzimuthalProjection projection = view.getProjection();
        if (projection != displayedProjection || displayedConditions == null) {
            if (projection != requestedProjection) refresh();
            return;
        }
        float[] window = view.visibleKm();
        if (window == null || displayedHz != RadioState.current().band) return;
        if (Math.max(window[2], window[3]) >= (float) (2 * AzimuthalProjection.RIM_KM)) {
            cancelDetail();
            view.setForecastDetail(null, 0, 0, 0, 0, 0);
            return;
        }
        if (java.util.Arrays.equals(window, detailWindow)) return;
        cancelDetail();
        detailWindow = window;
        long ticket = detailGeneration;
        PathMuf.Conditions conditions = displayedConditions;
        long hz = displayedHz;
        refinement = worker.submit(() -> {
            MufShade.Window patch = new MufShade.Window(window[0], window[1], window[2], window[3], DETAIL_SIZE);
            int[] pixels = new int[patch.width * patch.height];
            raster.render(projection, conditions, hz / 1e6, patch.width, patch.height, pixels,
                    patch.left, patch.top, patch.cell);
            main.post(() -> {
                if (ticket != detailGeneration || projection != view.getProjection()
                        || hz != RadioState.current().band || conditions != displayedConditions) return;
                view.setForecastDetail(pixels, patch.width, patch.height,
                        (float) patch.left, (float) patch.top, patch.cell);
            });
        });
    }

    private void compute(long request, AzimuthalProjection projection, long hz) {
        double mhz = hz / 1e6;
        try {
            if (ccir == null || modip == null || deciles == null) {
                try (InputStream in = context.getAssets().open("ccir.bin")) { ccir = Ccir.read(in); }
                try (InputStream in = context.getAssets().open("modip.bin")) { modip = Modip.read(in); }
                try (InputStream in = context.getAssets().open("p1239.bin")) { deciles = new MufDeciles(in); }
            }
            long now = System.currentTimeMillis();
            Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            utc.setTimeInMillis(now);
            int month = utc.get(Calendar.MONTH) + 1;
            double hours = utc.get(Calendar.HOUR_OF_DAY) + utc.get(Calendar.MINUTE) / 60.0;

            Double f107 = weather.flux(utc.get(Calendar.YEAR), month);
            SolarIndex sun = new SolarIndex(f107 == null ? DEFAULT_F107 : f107);
            Drap drap = weather.drap(now);
            SpaceWeather.Kp kp = weather.kp(now);
            if (Thread.currentThread().isInterrupted()) return;
            long time = now / REFRESH_MS;
            if (ionosphere == null || time != modelTime || modelFlux != sun.f107) {
                ionosphere = new Ionosphere(ccir, modip, deciles, sun, month, hours);
                modelTime = time;
                modelFlux = sun.f107;
            }
            PathMuf.Conditions conditions = new PathMuf.Conditions(ionosphere, drap, sun.r12, now,
                    kp == null ? Double.NaN : kp.value);
            int[] argb = new int[SIZE * SIZE];
            double rim = AzimuthalProjection.RIM_KM;
            raster.render(projection, conditions, mhz, SIZE, SIZE, argb, -rim, rim, 2 * rim / SIZE);
            String legend = String.format(Locale.US, "%.3f MHz short-path support · green stronger, amber weaker. SFI %.0f%s, %s, %s",
                    mhz, sun.f107, f107 == null ? " assumed" : " forecast",
                    drap == null ? "no D-RAP" : "D-RAP " + drap.validAt.substring(11)
                            + (drap.sensorWarning ? " (sensor warning)" : ""),
                    kp == null ? "Kp unavailable" : kp);
            main.post(() -> {
                if (!current(request, projection, hz)) return;
                displayedHz = hz;
                cancelDetail();
                displayedProjection = projection;
                displayedConditions = conditions;
                view.setForecast(argb, SIZE, projection);
                refine();
                view.setLegend(0, legend);
            });
        } catch (java.util.concurrent.CancellationException ignored) {
            // A newer viewport or frequency superseded this render.
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("MufOverlay", "MUF overlay failed", e);
            main.post(() -> {
                if (!current(request, projection, hz)) return;
                clear();
                view.setLegend(0, "MUF overlay unavailable");
            });
        }
    }
}
