package radio.yl3ask.ft8yl.map;

/**
 * Darkness over the azimuthal map for one moment: a square grid of cells over the map's km plane
 * (rim to rim), each shaded by the sun's elevation at its point. Daylight is clear, twilight
 * darkens towards nautical dusk (-12 degrees) and night is fully shaded. Cells beyond the rim are
 * clear. Computing per cell keeps the terminator right even where it runs through the QTH and
 * its antipode, which a projected outline cannot follow.
 */
public final class NightShade {
    /** Sun this far below the horizon or lower counts as full night. */
    static final double DUSK_DEG = 12;
    /** Alpha of full night, 0-255. */
    static final int NIGHT_ALPHA = 140;

    private NightShade() { }

    /** Fills {@code argb} ({@code size} x {@code size}, rows from north) with black at night's alpha. */
    public static void compute(AzimuthalProjection projection, double[] subsolar, int size, int[] argb) {
        double cell = 2 * AzimuthalProjection.RIM_KM / size;
        double[] latLon = new double[2];
        for (int row = 0; row < size; row++) {
            double y = AzimuthalProjection.RIM_KM - (row + 0.5) * cell;
            for (int col = 0; col < size; col++) {
                double x = -AzimuthalProjection.RIM_KM + (col + 0.5) * cell;
                int alpha = 0;
                if (projection.inverse(x, y, latLon)) {
                    double elevation = Sun.elevationDeg(latLon[0], latLon[1], subsolar);
                    double darkness = Math.max(0, Math.min(1, -elevation / DUSK_DEG));
                    alpha = (int) Math.round(darkness * NIGHT_ALPHA);
                }
                argb[row * size + col] = alpha << 24;
            }
        }
    }
}
