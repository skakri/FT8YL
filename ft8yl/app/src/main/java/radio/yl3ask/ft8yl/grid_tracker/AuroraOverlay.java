package radio.yl3ask.ft8yl.grid_tracker;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.map.AzimuthalMapView;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;

/** A separate opt-in layer. Zoom and band changes reuse the same geographic raster. */
final class AuroraOverlay {
    private static final long REFRESH = 10 * 60_000L;
    private static final int SIZE = 512;
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private final AzimuthalMapView view;
    private final File cache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "aurora"));
    private final Runnable tick = this::refresh;
    private final Runnable expire = () -> show(null, null);
    private Future<?> task;
    private boolean enabled, started;
    private long generation;

    AuroraOverlay(AzimuthalMapView view) {
        this.view = view;
        cache = new File(view.getContext().getCacheDir(), "swpc-aurora.json");
        view.setOnProjectionChanged(this::refresh);
    }

    boolean isEnabled() { return enabled; }

    void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        refresh();
    }

    void start() {
        started = true;
        refresh();
    }

    void stop() {
        started = false;
        refresh();
    }

    void close() {
        stop();
        view.setOnProjectionChanged(null);
        worker.shutdownNow();
    }

    private void refresh() {
        long ticket = ++generation;
        main.removeCallbacks(tick);
        if (task != null) task.cancel(true);
        AzimuthalProjection projection = view.getProjection();
        if (!started || !enabled || projection == null) {
            show(null, null);
            return;
        }
        main.postDelayed(tick, REFRESH);
        if (!view.hasAurora()) view.setLegend(2, view.getResources().getString(R.string.aurora_loading));
        task = worker.submit(() -> {
            AuroraForecast cached = SpaceWeather.aurora(cache);
            if (cached != null) {
                render(ticket, projection, cached);
                long age = System.currentTimeMillis() - cache.lastModified();
                if (age >= 0 && age < REFRESH) return;
            }
            if (SpaceWeather.updateAurora(cache))
                render(ticket, projection, SpaceWeather.aurora(cache));
            else if (cached == null) render(ticket, projection, null);
        });
    }

    private void render(long ticket, AzimuthalProjection projection, AuroraForecast model) {
        int[] pixels = model == null ? null : model.render(projection, SIZE);
        main.post(() -> {
            if (generation == ticket && projection == view.getProjection()) show(model, pixels);
        });
    }

    private void show(AuroraForecast model, int[] pixels) {
        main.removeCallbacks(expire);
        long remaining = model == null ? 0 : model.expires - System.currentTimeMillis();
        if (remaining > 0) {
            view.setAurora(pixels, SIZE);
            view.setLegend(2, view.getResources().getString(R.string.aurora_forecast, UTC.format(model.forecast)));
            main.postDelayed(expire, remaining);
        } else {
            view.setAurora(null, 0);
            view.setLegend(2, enabled && started && view.getProjection() != null
                    ? view.getResources().getString(R.string.aurora_unavailable) : null);
        }
    }
}
