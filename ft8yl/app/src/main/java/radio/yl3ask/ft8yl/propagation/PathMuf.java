package radio.yl3ask.ft8yl.propagation;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.map.Geodesy;
import radio.yl3ask.ft8yl.map.Sun;

/**
 * Whether a frequency can be used on the path from the QTH to a point, by the median ionosphere.
 *
 * <p>MUF: up to {@link #MAX_HOP_KM} the path is one F2 hop reflected at its midpoint; longer paths
 * take several equal hops, judged at the reflection points of the first and last hop (as ITU-R
 * P.533 does). At each, MUF(d) = foF2 sec(i), with the incidence angle i for hop length d at the
 * height that makes sec(i) at 3000 km equal M(3000)F2, so MUF(3000) = foF2 M(3000)F2 holds.
 *
 * <p>Absorption, an estimate: quiet-day D layer loss per hop after George and Bradley,
 * 677.2 sec(i100) I / ((f + 1.2)^1.98 + 10.2) dB with I = (1 + 0.0037 R12) cos(0.881 chi)^1.3
 * at the solar zenith angle chi, plus flare and proton absorption from D-RAP (1 dB at its
 * frequency, scaling as 1/f^2, twice per hop through the D layer).
 */
public final class PathMuf {
    public static final double MAX_HOP_KM = 4_000;
    /** Absorption above which the path is marginal, and above which closed. */
    public static final double LOSS_OPEN_DB = 30, LOSS_MARGINAL_DB = 45;
    /** Above the median MUF by up to this factor the band still opens on some days. */
    public static final double MARGINAL_FACTOR = 1.15;
    private static final double R = AzimuthalProjection.EARTH_RADIUS_KM;

    public enum State { OPEN, MARGINAL, CLOSED }

    /** Inputs for one moment; reusable for every point of a map. */
    public static final class Conditions {
        final Ionosphere ionosphere;
        final Drap drap; // may be null
        final double r12;
        final double[] subsolar;

        public Conditions(Ionosphere ionosphere, Drap drap, double r12, long utcMillis) {
            this.ionosphere = ionosphere;
            this.drap = drap;
            this.r12 = r12;
            this.subsolar = Sun.subsolarPoint(utcMillis);
        }
    }

    /** MUF in MHz and total absorption in dB for {@code mhz} on the path; written to {@code out}. */
    public static void evaluate(Conditions c, double lat1, double lon1, double lat2, double lon2,
                                double mhz, double[] out) {
        double distance = Math.max(50, Geodesy.distanceKm(lat1, lon1, lat2, lon2));
        int hops = (int) Math.max(1, Math.ceil(distance / MAX_HOP_KM));
        double hop = distance / hops;
        double[][] points = hops == 1
                ? new double[][]{Geodesy.intermediate(lat1, lon1, lat2, lon2, 0.5)}
                : new double[][]{Geodesy.intermediate(lat1, lon1, lat2, lon2, hop / 2 / distance),
                        Geodesy.intermediate(lat1, lon1, lat2, lon2, 1 - hop / 2 / distance)};
        double muf = Double.MAX_VALUE, loss = 0;
        double secD = secant(hop, 100);
        double flareScale = 2 * secD / (mhz * mhz);
        double quietScale = 677.2 * secD * (1 + 0.0037 * c.r12) / (Math.pow(mhz + 1.2, 1.98) + 10.2);
        for (double[] p : points) {
            double foF2 = c.ionosphere.foF2(p[0], p[1]);
            double height = heightFor(c.ionosphere.m3000(p[0], p[1]));
            muf = Math.min(muf, foF2 * secant(hop, height));
            double chi = 90 - Sun.elevationDeg(p[0], p[1], c.subsolar);
            double cosine = Math.cos(Math.toRadians(0.881 * chi));
            double hopLoss = chi < 102 && cosine > 0 ? quietScale * Math.pow(cosine, 1.3) : 0;
            if (c.drap != null) {
                double haf = c.drap.mhzAt(p[0], p[1]);
                hopLoss += flareScale * haf * haf;
            }
            loss += hopLoss * hops / points.length;
        }
        out[0] = muf;
        out[1] = loss;
    }

    public static State state(double mhz, double muf, double lossDb) {
        if (mhz <= muf && lossDb <= LOSS_OPEN_DB) return State.OPEN;
        if (mhz <= muf * MARGINAL_FACTOR && lossDb <= LOSS_MARGINAL_DB) return State.MARGINAL;
        return State.CLOSED;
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
