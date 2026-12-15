package radio.yl3ask.ft8yl.propagation;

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
