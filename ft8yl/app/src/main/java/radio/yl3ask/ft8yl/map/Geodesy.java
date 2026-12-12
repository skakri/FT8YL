package radio.yl3ask.ft8yl.map;

/** Great-circle distance, heading and paths on a sphere; degrees in, degrees and km out. */
public final class Geodesy {
    private Geodesy() { }

    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        return AzimuthalProjection.EARTH_RADIUS_KM * angle(lat1, lon1, lat2, lon2);
    }

    /** Initial heading from point 1 towards point 2, 0-360 degrees clockwise from north. */
    public static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1), phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /**
     * {@code segments + 1} points {lat, lon} along the shorter great circle from point 1 to point 2,
     * endpoints included. Antipodal points have no single great circle; only the ends are returned.
     */
    public static double[][] greatCircle(double lat1, double lon1, double lat2, double lon2, int segments) {
        double[] a = unit(lat1, lon1), b = unit(lat2, lon2);
        double omega = angle(lat1, lon1, lat2, lon2);
        double sinOmega = Math.sin(omega);
        if (segments < 1 || sinOmega < 1e-12) {
            return new double[][]{{lat1, lon1}, {lat2, lon2}};
        }
        double[][] points = new double[segments + 1][];
        for (int i = 0; i <= segments; i++) {
            double t = (double) i / segments;
            double wa = Math.sin((1 - t) * omega) / sinOmega, wb = Math.sin(t * omega) / sinOmega;
            double x = wa * a[0] + wb * b[0], y = wa * a[1] + wb * b[1], z = wa * a[2] + wb * b[2];
            points[i] = new double[]{Math.toDegrees(Math.atan2(z, Math.hypot(x, y))),
                    Math.toDegrees(Math.atan2(y, x))};
        }
        points[0] = new double[]{lat1, lon1};
        points[segments] = new double[]{lat2, lon2};
        return points;
    }

    /** The point {lat, lon} a fraction {@code f} (0-1) of the way along the great circle. */
    public static double[] intermediate(double lat1, double lon1, double lat2, double lon2, double f) {
        double omega = angle(lat1, lon1, lat2, lon2), sinOmega = Math.sin(omega);
        if (sinOmega < 1e-12) return new double[]{lat1, lon1};
        double[] a = unit(lat1, lon1), b = unit(lat2, lon2);
        double wa = Math.sin((1 - f) * omega) / sinOmega, wb = Math.sin(f * omega) / sinOmega;
        double x = wa * a[0] + wb * b[0], y = wa * a[1] + wb * b[1], z = wa * a[2] + wb * b[2];
        return new double[]{Math.toDegrees(Math.atan2(z, Math.hypot(x, y))), Math.toDegrees(Math.atan2(y, x))};
    }

    /** Central angle in radians, accurate for both tiny and near-antipodal separations. */
    static double angle(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1), phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double cross = Math.hypot(Math.cos(phi2) * Math.sin(dLon),
                Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon));
        double dot = Math.sin(phi1) * Math.sin(phi2) + Math.cos(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return Math.atan2(cross, dot);
    }

    private static double[] unit(double lat, double lon) {
        double phi = Math.toRadians(lat), lambda = Math.toRadians(lon);
        return new double[]{Math.cos(phi) * Math.cos(lambda), Math.cos(phi) * Math.sin(lambda), Math.sin(phi)};
    }
}
