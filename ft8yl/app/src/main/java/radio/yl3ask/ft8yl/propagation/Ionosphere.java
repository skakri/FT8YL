package radio.yl3ask.ft8yl.propagation;

import radio.yl3ask.ft8yl.map.Geodesy;

/** foF2 and M(3000)F2 for one moment on a 5 degree global grid, interpolated in between. */
public final class Ionosphere {
    private static final int STEP = 5, ROWS = 180 / STEP + 1, COLS = 360 / STEP + 1;
    private final Modip modip;
    final MufDeciles deciles;
    final int month;
    final double utHours;
    private final float[] foF2 = new float[ROWS * COLS];
    private final float[] m3000 = new float[ROWS * COLS];

    /** {@code month} 1-12, {@code utHours} 0-24. */
    public Ionosphere(Ccir ccir, Modip modip, MufDeciles deciles, SolarIndex sun, int month, double utHours) {
        this.modip = modip;
        this.deciles = deciles;
        this.month = month;
        this.utHours = utHours;
        for (int r = 0; r < ROWS; r++) {
            double lat = -90 + r * STEP;
            for (int c = 0; c < COLS; c++) {
                double lon = -180 + c * STEP;
                double mod = modip.at(lat, lon);
                // The maps are fitted to real data only; clamp to physical bounds.
                foF2[r * COLS + c] = (float) Math.max(0.5, ccir.foF2(month, utHours, lat, lon, mod, sun.ig12));
                m3000[r * COLS + c] = (float) Math.max(1.5, Math.min(4.5, ccir.m3000(month, utHours, lat, lon, mod, sun.r12)));
            }
        }
    }

    private static double hour(long millis) {
        return (millis / 60000 % 1440) / 60.0;
    }

    private static double logRatio(double observed, double model) {
        return Math.log(Math.max(0.4, Math.min(2.5, observed / model)));
    }

    /**
     * Construct a new model before publishing it to any raster workers. Compare each
     * source with CCIR at its own UTC hour, preserving the target hour's daily cycle.
     * The input grid has 72 columns. Our last column repeats the first at +180°.
     */
    public static Ionosphere corrected(Ccir ccir, Modip modip, MufDeciles deciles, SolarIndex sun,
            int month, long now, long slot, long valid, float[] fo, float[] cover, double[][] regions) {
        Ionosphere result = new Ionosphere(ccir, modip, deciles, sun, month, hour(now));
        if (fo == null && regions == null) return result;
        double[] logF = new double[ROWS * COLS], logM = new double[ROWS * COLS];
        double decay = 6 * 3600_000.0;
        if (fo != null) {
            Ionosphere then = new Ionosphere(ccir, modip, deciles, sun, month, hour(valid));
            double lag = Math.exp(-Math.abs(slot - valid) / decay);
            for (int i = 0; i < logF.length; i++) {
                int k = (i / COLS) * (COLS - 1) + (i % COLS) % (COLS - 1);
                logF[i] = cover[k] * lag * logRatio(fo[k], then.foF2[i]);
            }
        }
        if (regions != null) {
            Ionosphere then = new Ionosphere(ccir, modip, deciles, sun, month, hour(slot));
            then.apply(logF, logM, 1);
            then.refine(regions, logF, logM);
        }
        result.apply(logF, logM, Math.exp(-Math.abs(now - slot) / decay));
        return result;
    }

    private void apply(double[] logF, double[] logM, double weight) {
        for (int i = 0; i < foF2.length; i++) {
            foF2[i] = Math.max(0.5f, foF2[i] * (float) Math.exp(weight * logF[i]));
            m3000[i] = Math.max(1.5f, Math.min(4.5f, m3000[i] * (float) Math.exp(weight * logM[i])));
        }
    }

    // GIRO corrects only the residual after GloTEC. The background counts as one
    // observation, and regions without M(3000)F2 contribute no weight to that layer.
    private void refine(double[][] regions, double[] logF, double[] logM) {
        double[] f = new double[regions.length], m = new double[regions.length];
        for (int j = 0; j < regions.length; j++) {
            double[] p = regions[j];
            f[j] = logRatio(p[2], foF2(p[0], p[1]));
            if (p[3] > 0) m[j] = logRatio(p[3], m3000(p[0], p[1]));
        }
        for (int i = 0; i < foF2.length; i++) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            double lat = (i / COLS) * STEP - 90, lon = (i % COLS) * STEP - 180;
            double sumF = 0, sumM = 0, weightF = 1, weightM = 1;
            for (int j = 0; j < regions.length; j++) {
                double[] p = regions[j];
                double distance = Geodesy.distanceKm(lat, lon, p[0], p[1]) / 1500;
                double weight = Math.exp(-distance * distance);
                sumF += weight * f[j];
                weightF += weight;
                if (p[3] > 0) {
                    sumM += weight * m[j];
                    weightM += weight;
                }
            }
            logF[i] += sumF / weightF;
            logM[i] += sumM / weightM;
        }
    }

    double magneticLatitude(double lat, double lon) { return modip.at(lat, lon); }

    public double foF2(double lat, double lon) { return interpolate(foF2, lat, lon); }

    public double m3000(double lat, double lon) { return interpolate(m3000, lat, lon); }

    private static double interpolate(float[] grid, double lat, double lon) {
        double r = Math.max(0, Math.min(ROWS - 1.000001, (lat + 90) / STEP));
        double c = Math.max(0, Math.min(COLS - 1.000001, (((lon + 180) % 360 + 360) % 360) / STEP));
        int r0 = (int) r, c0 = (int) c;
        double fr = r - r0, fc = c - c0;
        double v0 = grid[r0 * COLS + c0] * (1 - fc) + grid[r0 * COLS + c0 + 1] * fc;
        double v1 = grid[(r0 + 1) * COLS + c0] * (1 - fc) + grid[(r0 + 1) * COLS + c0 + 1] * fc;
        return v0 * (1 - fr) + v1 * fr;
    }
}
