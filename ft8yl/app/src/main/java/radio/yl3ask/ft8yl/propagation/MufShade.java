package radio.yl3ask.ft8yl.propagation;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;

/**
 * Where a frequency is usable from the QTH, over the azimuthal map's km plane: a square grid of
 * cells (rim to rim, rows from north) coloured open or marginal, clear where closed or beyond the
 * rim. Same layout as the night shade, so the map draws both the same way.
 */
public final class MufShade {
    // Interpolate opacity as well as hue so weak support fades into the map.
    static int colour(double support) {
        if (!(support > 0)) return 0;
        double t = Math.max(0, Math.min(1, (support - 0.30) / 0.50));
        int alpha = (int) Math.round(85 * Math.sqrt(Math.min(1, support)));
        int red = (int) Math.round(245 - 211 * t);
        int green = (int) Math.round(183 + 14 * t);
        int blue = (int) Math.round(11 + 83 * t);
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
        PathMuf.Evaluator evaluator = new PathMuf.Evaluator(projection, conditions, mhz);
        for (int row = 0; row < size; row++) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            double y = topKm - (row + 0.5) * cell;
            for (int col = 0; col < size; col++) {
                double x = leftKm + (col + 0.5) * cell;
                argb[row * size + col] = colour(evaluator.cellSupport(x, y, cell));
            }
        }
    }
}
