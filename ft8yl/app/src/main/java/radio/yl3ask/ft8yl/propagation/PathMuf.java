package radio.yl3ask.ft8yl.propagation;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.map.Sun;

/**
 * Whether a frequency can be used on the path from the QTH to a point, by the median ionosphere.
 *
 * <p>Compare equal-length F2 modes on the short path. The weakest reflection
 * limits the mode MUF. Sum absorption at every hop, including interior hops.
 * An azimuthal equidistant map radius follows the great circle from the station.
 *
 * <p>Absorption, an estimate: quiet-day D layer loss per hop after George and Bradley,
 * 677.2 sec(i90) I / ((f + 1.2)^1.98 + 10.2) dB with I = (1 + 0.0037 R12) cos(0.881 chi)^1.3
 * at the solar zenith angle chi, plus flare and proton absorption from D-RAP (1 dB at its
 * frequency for a vertical round trip, scaled by the NOAA 1.5 power law).
 */
public final class PathMuf {
    public static final double MAX_HOP_KM = 4_000;
    /** Absorption above which the path is marginal, and above which closed. */
    public static final double LOSS_OPEN_DB = 30, LOSS_MARGINAL_DB = 45;
    private static final int MAX_HOPS = 8;
    /** Above the median MUF by up to this factor the band still opens on some days. */
    public static final double MARGINAL_FACTOR = 1.15;
    private static final double R = AzimuthalProjection.EARTH_RADIUS_KM;

    public enum State { OPEN, MARGINAL, CLOSED }

    /** Inputs for one moment; reusable for every point of a map. */
    public static final class Conditions {
        final Ionosphere ionosphere;
        final Drap drap; // may be null
        final double r12, disturbance;
        final double[] subsolar;

        public Conditions(Ionosphere ionosphere, Drap drap, double r12, long utcMillis) {
            this(ionosphere, drap, r12, utcMillis, Double.NaN);
        }

        public Conditions(Ionosphere ionosphere, Drap drap, double r12, long utcMillis, double kp) {
            // Kp is planetary. Use a bounded confidence adjustment, not a local foF2 measurement.
            disturbance = Double.isFinite(kp) ? ramp(kp, 4, 9) : 0;
            this.ionosphere = ionosphere;
            this.drap = drap;
            this.r12 = r12;
            this.subsolar = Sun.subsolarPoint(utcMillis);
        }
    }

    /** ITU-R P.533-14 section 3.6 curve with approximate 0.85/1.15
     * decile ratios. Estimates F2 support only, before absorption or fading. */
    public static double probability(double mhz, double medianMuf) {
        if (medianMuf <= 0) return 0;
        double ratio = mhz / medianMuf;
        double tail = 0.8 / (1 + Math.abs(ratio - 1) / (MARGINAL_FACTOR - 1));
        return Math.max(0, Math.min(1, ratio <= 1 ? 1.3 - tail : tail - 0.3));
    }

    private static double ramp(double x, double low, double high) {
        double t = Math.max(0, Math.min(1, (x - low) / (high - low)));
        return t * t * (3 - 2 * t);
    }

    /** Reuse one evaluator per raster. All mutable scratch storage belongs to its worker. */
    public static final class Evaluator {
        private final AzimuthalProjection projection;
        private final Conditions conditions;
        private final double mhz, quietScale;
        private final double[] point = new double[2];
        double muf, loss;
        int hops;

        public Evaluator(AzimuthalProjection projection, Conditions conditions, double mhz) {
            this.projection = projection;
            this.conditions = conditions;
            this.mhz = mhz;
            quietScale = 677.2 * (1 + 0.0037 * conditions.r12) / (Math.pow(mhz + 1.2, 1.98) + 10.2);
        }

        private double verticalLoss(double x, double y, double fraction) {
            projection.inverse(x * fraction, y * fraction, point);
            double chi = 90 - Sun.elevationDeg(point[0], point[1], conditions.subsolar);
            double quiet = chi >= 102 ? 0 : quietScale * Math.pow(Math.cos(Math.toRadians(0.881 * chi)), 1.3);
            if (conditions.drap == null) return quiet;
            double ratio = conditions.drap.mhzAt(point[0], point[1]) / mhz;
            return quiet + ratio * Math.sqrt(ratio);
        }

        /** Relative support after loss and geometry. Modes share the same
         * ionosphere, so take the best score rather than multiplying odds. */
        public double support(double x, double y) {
            double distance = Math.hypot(x, y);
            if (distance > AzimuthalProjection.RIM_KM) return 0;
            int first = Math.max(1, (int) Math.ceil(distance / MAX_HOP_KM));
            double best = -1;
            modes: for (int n = first; n <= MAX_HOPS && best < 1; n++) {
                double hop = Math.max(50, distance) / n;
                // Fade out near the range limit instead of abruptly dropping a mode.
                double geometry = 1 - ramp(hop, 3200, MAX_HOP_KM);
                if (geometry <= best) continue;
                double elevation = elevation(hop);
                double incidence = incidence(elevation);
                double offset = R * (Math.PI / 2 - elevation - incidence) / hop;
                double secD = 1 / Math.cos(incidence);
                // P.533 equation 27 assigns 2 dB per intermediate ground reflection.
                double modeMuf = Double.POSITIVE_INFINITY, modeLoss = 2.0 * (n - 1), exposure = 0;
                for (int i = 0; i < n; i++) {
                    double fraction = (i + 0.5) / n;
                    projection.inverse(x * fraction, y * fraction, point);
                    double lat = point[0], lon = point[1];
                    Ionosphere ion = conditions.ionosphere;
                    double height = heightFor(ion.m3000(lat, lon));
                    double hopMuf = ion.foF2(lat, lon) * secant(hop, height);
                    modeMuf = Math.min(modeMuf, hopMuf);
                    // Each additional hop can only decrease the limiting MUF
                    // and increase absorption. Avoid scoring dominated modes.
                    if (geometry * probability(mhz, modeMuf) <= best) continue modes;
                    // Both vertical loss estimates describe a round trip.
                    modeLoss += 0.5 * secD * (verticalLoss(x, y, (i + offset) / n)
                            + verticalLoss(x, y, (i + 1 - offset) / n));
                    if (best >= 0 && modeLoss >= LOSS_MARGINAL_DB) continue modes;
                    if (conditions.disturbance > 0)
                        exposure = Math.max(exposure, ramp(Math.abs(ion.magneticLatitude(lat, lon)), 45, 70));
                }
                double absorption = 1 - ramp(modeLoss, LOSS_OPEN_DB, LOSS_MARGINAL_DB);
                double storm = 1 - conditions.disturbance * (0.10 + 0.40 * exposure);
                double score = probability(mhz, modeMuf) * geometry * absorption * storm;
                if (score > best) {
                    best = score;
                    muf = modeMuf;
                    loss = modeLoss;
                    hops = n;
                }
            }
            return best;
        }
    }

    /** Selected mode MUF in MHz and total loss in dB. */
    public static void evaluate(Conditions c, double lat1, double lon1, double lat2, double lon2,
                                double mhz, double[] out) {
        AzimuthalProjection projection = new AzimuthalProjection(lat1, lon1);
        projection.forward(lat2, lon2, out);
        Evaluator evaluator = new Evaluator(projection, c, mhz);
        evaluator.support(out[0], out[1]);
        out[0] = evaluator.muf;
        out[1] = evaluator.loss;
    }

    public static State state(double mhz, double muf, double lossDb) {
        if (mhz <= muf && lossDb <= LOSS_OPEN_DB) return State.OPEN;
        if (mhz <= muf * MARGINAL_FACTOR && lossDb <= LOSS_MARGINAL_DB) return State.MARGINAL;
        return State.CLOSED;
    }

    // P.533 §5.2 reference ray to 300 km, crossing the D layer at 90 km.
    static double elevation(double hopKm) {
        double angle = hopKm / (2 * R);
        return Math.atan2(Math.cos(angle) - R / (R + 300), Math.sin(angle));
    }

    static double incidence(double elevation) {
        return Math.asin(R * Math.cos(elevation) / (R + 90));
    }

    /** sec of the incidence angle at {@code heightKm} for a hop of {@code hopKm} over a sphere. */
    static double secant(double hopKm, double heightKm) {
        double theta = hopKm / 2 / R, top = R + heightKm;
        double path = Math.sqrt(R * R + top * top - 2 * R * top * Math.cos(theta));
        double sinI = Math.min(0.999999, R * Math.sin(theta) / path);
        return 1 / Math.sqrt(1 - sinI * sinI);
    }

    /** The reflection height at which sec(i) for a 3000 km hop equals M(3000)F2. */
    static double heightFor(double m3000) {
        double theta = 1500 / R;
        double sinI = Math.sqrt(Math.max(1e-9, 1 - 1 / (m3000 * m3000)));
        double path = R * Math.sin(theta) / sinI;
        double top = R * Math.cos(theta) + Math.sqrt(Math.max(0, path * path - R * R * Math.sin(theta) * Math.sin(theta)));
        return Math.max(100, top - R);
    }
}
