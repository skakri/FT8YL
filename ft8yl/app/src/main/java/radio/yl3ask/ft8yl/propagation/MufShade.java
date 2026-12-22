package radio.yl3ask.ft8yl.propagation;

import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;

/**
 * Where a frequency is usable from the QTH, over the azimuthal map's km plane: a square grid of
 * cells (rim to rim, rows from north) coloured open or marginal, clear where closed or beyond the
 * rim. Same layout as the night shade, so the map draws both the same way.
 */
public final class MufShade {
    // Propotrack's amber to green. Interpolate opacity as well as hue so weak support fades into the map.
    static int colour(double support) {
        if (!(support > 0)) return 0;
        double t = Math.max(0, Math.min(1, (support - 0.28) / 0.58));
        int alpha = (int) Math.round(150 * Math.sqrt(Math.min(1, support)));
        int red = (int) Math.round(240 - 200 * t);
        int green = (int) Math.round(157 + 47 * t);
        int blue = (int) Math.round(45 + 99 * t);
        return (alpha << 24) | (red << 16) | (green << 8) | blue;
    }

    private MufShade() { }

    /** The whole disc. */
    public static void compute(AzimuthalProjection projection, PathMuf.Conditions conditions,
                               double mhz, int size, int[] argb) {
        double rim = AzimuthalProjection.RIM_KM;
        compute(projection, conditions, mhz, size, argb, -rim, rim, 2 * rim / size);
    }

    /** A square window of the km plane: west edge {@code leftKm}, north edge {@code topKm}. */
    public static void compute(AzimuthalProjection projection, PathMuf.Conditions conditions,
                               double mhz, int size, int[] argb, double leftKm, double topKm, double cell) {
        rows(projection, conditions, mhz, size, size, argb, leftKm, topKm, cell, new AtomicInteger());
    }

    /** Crop the original square in whole cells so panning keeps the same sample locations.
     * Keep a one-cell border for bilinear filtering on the short axis. */
    public static final class Window {
        public final int width, height;
        public final double left, top;
        public final float cell;

        public Window(float centerX, float centerY, float spanX, float spanY, int size) {
            float rim = (float) AzimuthalProjection.RIM_KM;
            float side = Math.max(spanX, spanY);
            cell = side / size;
            float west = Math.max(-rim, Math.min(rim - side, centerX - side / 2));
            float north = Math.min(rim, Math.max(-rim + side, centerY + side / 2));
            int x = Math.max(0, (int) Math.floor((centerX - spanX / 2 - west) / cell) - 1);
            int y = Math.max(0, (int) Math.floor((north - centerY - spanY / 2) / cell) - 1);
            width = Math.min(size, (int) Math.ceil((centerX + spanX / 2 - west) / cell) + 1) - x;
            height = Math.min(size, (int) Math.ceil((north - centerY + spanY / 2) / cell) + 1) - y;
            left = west + x * (double) cell;
            top = north - y * (double) cell;
        }
    }

    /** Owned by the map. Only the background coordinator waits for the raster. */
    public static final class Renderer implements AutoCloseable {
        private final ThreadPoolExecutor pool;

        public Renderer(int threads) {
            pool = new ThreadPoolExecutor(threads, threads, 15, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(), r -> new Thread(r, "muf-raster"));
            pool.allowCoreThreadTimeOut(true);
        }

        public void render(AzimuthalProjection projection, PathMuf.Conditions conditions, double mhz,
                           int width, int height, int[] argb, double leftKm, double topKm, double cell) {
            AtomicInteger next = new AtomicInteger();
            Callable<Void> task = () -> {
                rows(projection, conditions, mhz, width, height, argb, leftKm, topKm, cell, next);
                return null;
            };
            try {
                // invokeAll cancels unfinished stripes when the coordinator is interrupted.
                for (Future<Void> result : pool.invokeAll(Collections.nCopies(pool.getCorePoolSize(), task)))
                    result.get();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new CancellationException();
            } catch (ExecutionException failed) {
                throw new IllegalStateException("MUF raster failed", failed.getCause());
            }
        }

        @Override public void close() {
            pool.shutdown();
        }
    }

    private static void rows(AzimuthalProjection projection, PathMuf.Conditions conditions, double mhz,
                             int width, int height, int[] argb, double leftKm, double topKm, double cell,
                             AtomicInteger next) {
        // Rows near the rim are much cheaper. Claim them dynamically, with private path scratch.
        PathMuf.Evaluator evaluator = new PathMuf.Evaluator(projection, conditions, mhz);
        for (int row; (row = next.getAndIncrement()) < height;) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            double y = topKm - (row + 0.5) * cell;
            for (int col = 0; col < width; col++) {
                double x = leftKm + (col + 0.5) * cell;
                argb[row * width + col] = colour(evaluator.cellSupport(x, y, cell));
            }
        }
    }
}
