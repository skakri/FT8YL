package radio.yl3ask.ft8yl.propagation;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.map.Geodesy;

/** Regional Es observations and single-hop estimates for a 110 km shell. */
public final class SporadicE {
    private static final double R = AzimuthalProjection.EARTH_RADIUS_KM, HEIGHT = 110;
    private static final double MAX_HOP = 2 * R * Math.acos(R / (R + HEIGHT));
    private final double[][] cells;

    public SporadicE(double[][] cells) { this.cells = cells; }
    public int size() { return cells.length; }
    public double latitude(int i) { return cells[i][0]; }
    public double longitude(int i) { return cells[i][1]; }
    public double muf(int i) { return cells[i][2]; }

    private static double secant(double distance) {
        double angle = distance / (2 * R);
        double h = HEIGHT + R * (1 - Math.cos(angle));
        return Math.hypot(R * Math.sin(angle), h) / h;
    }

    /** The nearest reporting region within 200 km of the short-path midpoint. */
    public double estimate(AzimuthalProjection home, double lat, double lon) {
        double distance = home.distanceKm(lat, lon);
        if (distance <= 0 || distance > MAX_HOP) return Double.NaN;
        double[] mid = Geodesy.intermediate(home.centerLat(), home.centerLon(), lat, lon, 0.5);
        double nearest = 200, value = Double.NaN;
        for (double[] cell : cells) {
            double km = Geodesy.distanceKm(mid[0], mid[1], cell[0], cell[1]);
            if (km <= nearest) {
                nearest = km;
                value = cell[2];
            }
        }
        return value * secant(distance) / secant(2000);
    }
}
