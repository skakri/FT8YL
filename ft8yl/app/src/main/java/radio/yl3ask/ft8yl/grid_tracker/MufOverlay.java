package radio.yl3ask.ft8yl.grid_tracker;

import radio.yl3ask.ft8yl.RadioState;
import radio.yl3ask.ft8yl.R;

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
    private final ExecutorService measurements = Executors.newSingleThreadExecutor();
    private final IonFeed feed;
    private Future<?> collecting;
    private IonSnapshot snapshot = IonSnapshot.EMPTY, modelSnapshot;
    private boolean esEnabled;
    private final Runnable expireEs = this::showEs;
    private final Runnable tick = this::poll;
    private boolean enabled, started; // Wait for the saved layer preferences before going online.
    private Future<?> rendering, fetching, refinement;
    /** One finished global render and what it was made from. */
    private static final class Forecast {
        final int[] argb;
        final AzimuthalProjection projection;
        final long hz;
        final PathMuf.Conditions conditions;
        final String legend;

        Forecast(int[] argb, AzimuthalProjection projection, long hz, PathMuf.Conditions conditions, String legend) {
            this.argb = argb;
            this.projection = projection;
            this.hz = hz;
            this.conditions = conditions;
            this.legend = legend;
        }
    }

    // Kept when the map closes. A reopened map shows it until a new render is ready.
    private static Forecast last;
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
        this(context, view, new IonFeed(context.getCacheDir()), new SpaceWeather(context.getCacheDir()));
    }

    MufOverlay(Context context, AzimuthalMapView view, IonFeed feed, SpaceWeather weather) {
        this.context = context.getApplicationContext();
        this.view = view;
        this.feed = feed;
        this.weather = weather;
        view.setOnViewportSettled(this::refine);
    }

    boolean isEnabled() {
        return enabled;
    }

    void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        if (!on) {
            cancel();
            clear();
        }
        poll();
    }

    boolean isEsEnabled() { return esEnabled; }

    void setEsEnabled(boolean on) {
        if (on == esEnabled) return;
        esEnabled = on;
        showEs();
        if (!enabled) {
            if (!on) cancel();
            else poll();
        }
    }

    private void showEs() {
        main.removeCallbacks(expireEs);
        long now = System.currentTimeMillis();
        boolean visible = started && esEnabled;
        boolean fresh = visible && snapshot.hasEs(now);
        view.setSporadicE(fresh ? snapshot.es : null, RadioState.current().band / 1e6);
        String legend = null;
        if (visible) {
            if (!fresh) legend = context.getString(R.string.es_unavailable);
            else {
                legend = context.getString(snapshot.es.size() == 0 ? R.string.es_empty : R.string.es_forecast,
                        IonSnapshot.utc(snapshot.time));
                main.postDelayed(expireEs, snapshot.time + 20 * IonSnapshot.MINUTE - now);
            }
        }
        view.setLegend(3, legend);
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
        measurements.shutdownNow();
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
        if (collecting != null) collecting.cancel(true);
        main.removeCallbacks(expireEs);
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
        if (!started || (!enabled && !esEnabled)) return;
        refresh();
        if (collecting == null || collecting.isDone()) {
            collecting = measurements.submit(() -> feed.update(System.currentTimeMillis(), next ->
                    main.post(() -> {
                        if (!started || (!enabled && !esEnabled) || snapshot == next) return;
                        snapshot = next;
                        refresh();
                    })));
        }
        if (enabled && (fetching == null || fetching.isDone())) {
            fetching = downloads.submit(() -> {
                if (weather.update()) main.post(this::refresh);
            });
        }
        main.removeCallbacks(tick);
        main.postDelayed(tick, REFRESH_MS);
    }

    void refresh() {
        if (started && esEnabled) showEs();
        if (!enabled || !started) return;
        long request = ++generation;
        if (rendering != null) rendering.cancel(true);
        long hz = RadioState.current().band;
        if (displayedHz != 0 && displayedHz != hz) clear();
        AzimuthalProjection projection = view.getProjection();
        if (projection == null || hz <= 0) return;
        if (displayedConditions == null && last != null && last.projection == projection && last.hz == hz) show(last);
        cancelDetail();
        requestedProjection = projection;
        IonSnapshot inputs = snapshot;
        rendering = worker.submit(() -> compute(request, projection, hz, inputs));
    }

    private void show(Forecast next) {
        displayedHz = next.hz;
        cancelDetail();
        displayedProjection = next.projection;
        displayedConditions = next.conditions;
        view.setForecast(next.argb, SIZE, next.projection);
        view.setLegend(0, next.legend);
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

    private void compute(long request, AzimuthalProjection projection, long hz, IonSnapshot inputs) {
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

            Double f107 = weather.flux(utc.get(Calendar.YEAR), month);
            SolarIndex sun = new SolarIndex(inputs.hasFlux(now) ? inputs.flux : f107 == null ? DEFAULT_F107 : f107);
            Drap drap = weather.drap(now);
            SpaceWeather.Kp kp = weather.kp(now);
            if (Thread.currentThread().isInterrupted()) return;
            long time = now / IonSnapshot.MINUTE;
            IonSnapshot corrections = inputs.fresh(now) ? inputs : IonSnapshot.EMPTY;
            if (ionosphere == null || time != modelTime || modelFlux != sun.f107 || corrections != modelSnapshot) {
                ionosphere = Ionosphere.corrected(ccir, modip, deciles, sun, month, now, inputs.time, inputs.f2Time,
                        inputs.hasF2(now) ? inputs.fo : null, inputs.coverage,
                        inputs.hasRegions(now) ? inputs.regions : null);
                modelSnapshot = corrections;
                modelTime = time;
                modelFlux = sun.f107;
            }
            PathMuf.Conditions conditions = new PathMuf.Conditions(ionosphere, drap, sun.r12, now,
                    kp == null ? Double.NaN : kp.value);
            int[] argb = new int[SIZE * SIZE];
            double rim = AzimuthalProjection.RIM_KM;
            raster.render(projection, conditions, mhz, SIZE, SIZE, argb, -rim, rim, 2 * rim / SIZE);
            String legend = String.format(Locale.US, "%.3f MHz short path: green likely open, amber less likely. %s %.0f %s, %s, %s",
                    mhz, inputs.hasFlux(now) ? "Effective flux" : "Flux", sun.f107, inputs.sources(now, f107 != null),
                    drap == null ? "no D-RAP" : "D-RAP " + drap.validAt.substring(11)
                            + (drap.cause == null ? "" : " (" + drap.cause + ")"),
                    kp == null ? "Kp unavailable" : kp);
            main.post(() -> {
                if (!current(request, projection, hz)) return;
                last = new Forecast(argb, projection, hz, conditions, legend);
                show(last);
                refine();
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
