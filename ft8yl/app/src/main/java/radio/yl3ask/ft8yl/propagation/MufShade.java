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

    public static void compute(AzimuthalProjection projection, PathMuf.Conditions conditions,
                               double mhz, int size, int[] argb) {
        double cell = 2 * AzimuthalProjection.RIM_KM / size;
        double[] latLon = new double[2], result = new double[2];
        for (int row = 0; row < size; row++) {
            double y = AzimuthalProjection.RIM_KM - (row + 0.5) * cell;
            for (int col = 0; col < size; col++) {
                double x = -AzimuthalProjection.RIM_KM + (col + 0.5) * cell;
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
