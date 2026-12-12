package radio.yl3ask.ft8yl.map;

/**
 * Where the sun is overhead, and how high it stands anywhere, for day/night shading and the gray
 * line. Low-precision solar coordinates (Astronomical Almanac), good to about 0.01 degrees.
 */
public final class Sun {
    private Sun() { }

    /** {lat, lon} in degrees of the point with the sun at the zenith at {@code utcMillis}. */
    public static double[] subsolarPoint(long utcMillis) {
        double n = utcMillis / 86_400_000.0 + 2440587.5 - 2451545.0; // days since J2000.0
        double meanLon = 280.460 + 0.9856474 * n;
        double meanAnomaly = Math.toRadians(357.528 + 0.9856003 * n);
        double eclipticLon = Math.toRadians(meanLon + 1.915 * Math.sin(meanAnomaly)
                + 0.020 * Math.sin(2 * meanAnomaly));
        double obliquity = Math.toRadians(23.439 - 0.0000004 * n);
        double declination = Math.asin(Math.sin(obliquity) * Math.sin(eclipticLon));
        double rightAscension = Math.toDegrees(Math.atan2(Math.cos(obliquity) * Math.sin(eclipticLon),
                Math.cos(eclipticLon)));
        double siderealDeg = 280.46061837 + 360.98564736629 * n;
        return new double[]{Math.toDegrees(declination),
                AzimuthalProjection.normalizeLon(rightAscension - siderealDeg)};
    }

    /** Sun's elevation above the horizon in degrees at a point, given the subsolar point. */
    public static double elevationDeg(double lat, double lon, double[] subsolar) {
        return 90 - Math.toDegrees(Geodesy.angle(lat, lon, subsolar[0], subsolar[1]));
    }
}
