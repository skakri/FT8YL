package radio.yl3ask.ft8yl.map;

import java.util.Random;

public class MapMathTest {
    private static void near(double actual, double expected, double tolerance, String what) {
        if (Math.abs(actual - expected) > tolerance)
            throw new AssertionError(what + ": " + actual + " vs " + expected);
    }

    public static void main(String[] args) {
        double[] riga = {56.9496, 24.1052};
        AzimuthalProjection map = new AzimuthalProjection(riga[0], riga[1]);
        double[] xy = new double[2], ll = new double[2];

        // Distances and headings from Riga, reference values from a separate haversine computation.
        near(map.distanceKm(35.6762, 139.6503), 8081.6, 0.5, "Riga-Tokyo km");
        near(map.bearingDeg(35.6762, 139.6503), 50.15, 0.05, "Riga-Tokyo heading");
        near(map.distanceKm(40.7128, -74.0060), 6757.1, 0.5, "Riga-New York km");
        near(map.bearingDeg(40.7128, -74.0060), 300.69, 0.05, "Riga-New York heading");
        near(map.distanceKm(-33.8688, 151.2093), 15318.8, 0.5, "Riga-Sydney km");

        // On the map, a point's distance from the centre is its true distance, and its direction
        // is the beam heading.
        map.forward(35.6762, 139.6503, xy);
        near(Math.hypot(xy[0], xy[1]), 8081.6, 0.5, "Tokyo map radius");
        near((Math.toDegrees(Math.atan2(xy[0], xy[1])) + 360) % 360, 50.15, 0.05, "Tokyo map angle");

        // The centre is the origin; due north is straight up.
        map.forward(riga[0], riga[1], xy);
        near(xy[0], 0, 1e-9, "centre x"); near(xy[1], 0, 1e-9, "centre y");
        map.forward(riga[0] + 10, riga[1], xy);
        near(xy[0], 0, 1e-6, "north x");
        near(xy[1], AzimuthalProjection.EARTH_RADIUS_KM * Math.toRadians(10), 1e-6, "north y");

        // The antipode lies on the rim; beyond the rim nothing maps back.
        map.forward(-riga[0], riga[1] - 180, xy);
        near(Math.hypot(xy[0], xy[1]), AzimuthalProjection.RIM_KM, 1e-6, "antipode on the rim");
        if (map.inverse(AzimuthalProjection.RIM_KM + 1, 0, ll)) throw new AssertionError("beyond the rim mapped");

        // forward then inverse returns the same point, everywhere but the antipode itself.
        Random random = new Random(7);
        for (int i = 0; i < 10_000; i++) {
            double lat = random.nextDouble() * 180 - 90, lon = random.nextDouble() * 360 - 180;
            if (map.distanceKm(lat, lon) > AzimuthalProjection.RIM_KM - 1) continue;
            map.forward(lat, lon, xy);
            if (!map.inverse(xy[0], xy[1], ll)) throw new AssertionError("inside point rejected");
            near(ll[0], lat, 1e-7, "round trip lat");
            if (Math.abs(lat) < 89.999) near(Math.abs(AzimuthalProjection.normalizeLon(ll[1] - lon)), 0, 1e-7, "round trip lon");
        }

        // Great circles: the 0,0 to 0,90 path runs along the equator through 0,45.
        double[][] path = Geodesy.greatCircle(0, 0, 0, 90, 2);
        near(path[1][0], 0, 1e-9, "midpoint lat"); near(path[1][1], 45, 1e-9, "midpoint lon");
        // Every point of the Riga-Tokyo path is on a straight line from the centre of a Riga map.
        double[][] toTokyo = Geodesy.greatCircle(riga[0], riga[1], 35.6762, 139.6503, 32);
        for (double[] p : toTokyo) {
            if (Math.abs(p[0] - riga[0]) < 1e-9 && Math.abs(p[1] - riga[1]) < 1e-9) continue;
            map.forward(p[0], p[1], xy);
            near((Math.toDegrees(Math.atan2(xy[0], xy[1])) + 360) % 360, 50.15, 0.05, "path off the radial");
        }
        if (Geodesy.greatCircle(0, 0, 0, 180, 8).length != 2) throw new AssertionError("antipodal path invented");
        near(AzimuthalProjection.normalizeLon(190), -170, 1e-9, "lon wrap");

        // Subsolar point, reference values from NOAA's solar position algorithm.
        double[] december = Sun.subsolarPoint(1797076800000L); // 2026-12-12 12:00 UTC
        near(december[0], -23.095, 0.05, "December declination");
        near(december[1], -1.571, 0.1, "December subsolar lon");
        double[] june = Sun.subsolarPoint(1782030240000L); // 2026-06-21 08:24 UTC
        near(june[0], 23.438, 0.05, "June solstice declination");
        near(june[1], 54.448, 0.1, "June subsolar lon");
        double[] march = Sun.subsolarPoint(1774017960000L); // 2026-03-20 14:46 UTC
        near(march[0], 0.002, 0.05, "March equinox declination");
        near(march[1], -39.65, 0.1, "March subsolar lon");
        // The sun is at the zenith over the subsolar point, and on the horizon 90 degrees away.
        near(Sun.elevationDeg(december[0], december[1], december), 90, 1e-9, "zenith");
        near(Sun.elevationDeg(december[0] + 90 > 90 ? 0 : december[0] + 90, december[1], december), 0, 1e-6, "horizon");
        System.out.println("Map math passed");
    }
}
