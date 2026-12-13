package radio.yl3ask.ft8yl.propagation;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;

/**
 * Where a frequency is usable from the QTH, over the azimuthal map's km plane: a square grid of
 * cells (rim to rim, rows from north) coloured open or marginal, clear where closed or beyond the
 * rim. Same layout as the night shade, so the map draws both the same way.
 */
public final class MufShade {
    public static final int OPEN = 0x5522c55e, MARGINAL = 0x40f5b70b;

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
        double[] latLon = new double[2], result = new double[2];
        for (int row = 0; row < size; row++) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            double y = topKm - (row + 0.5) * cell;
            for (int col = 0; col < size; col++) {
                double x = leftKm + (col + 0.5) * cell;
                int colour = 0;
                if (projection.inverse(x, y, latLon)) {
                    PathMuf.evaluate(conditions, projection.centerLat(), projection.centerLon(),
                            latLon[0], latLon[1], mhz, result);
                    PathMuf.State state = PathMuf.state(mhz, result[0], result[1]);
                    colour = state == PathMuf.State.OPEN ? OPEN : state == PathMuf.State.MARGINAL ? MARGINAL : 0;
                }
                argb[row * size + col] = colour;
            }
        }
    }
}
