package radio.yl3ask.ft8yl.map;

/**
 * Azimuthal equidistant projection centred on one point (the QTH). A straight line from the centre
 * is the great-circle path: its direction is the beam heading and its length the true distance.
 * The plane is in km, x east and y north of the centre; the antipode is the rim at
 * {@link #RIM_KM}.
 */
public final class AzimuthalProjection {
    /** The same mean radius MaidenheadGrid uses, so map rings agree with distances shown elsewhere. */
    public static final double EARTH_RADIUS_KM = 6371.393;
    public static final double RIM_KM = Math.PI * EARTH_RADIUS_KM;

    private final double centerLat;
    private final double centerLon;
    private final double sinLat0;
    private final double cosLat0;

    /** Centre in degrees. */
    public AzimuthalProjection(double centerLat, double centerLon) {
        this.centerLat = centerLat;
        this.centerLon = centerLon;
        double phi0 = Math.toRadians(centerLat);
        sinLat0 = Math.sin(phi0);
        cosLat0 = Math.cos(phi0);
    }

    public double centerLat() { return centerLat; }
    public double centerLon() { return centerLon; }

    /** Writes {x, y} in km for a point in degrees into {@code out}. */
    public void forward(double lat, double lon, double[] out) {
        double phi = Math.toRadians(lat);
        double dLon = Math.toRadians(lon - centerLon);
        double sinPhi = Math.sin(phi), cosPhi = Math.cos(phi);
        double east = cosPhi * Math.sin(dLon);
        double north = cosLat0 * sinPhi - sinLat0 * cosPhi * Math.cos(dLon);
        double cosC = sinLat0 * sinPhi + cosLat0 * cosPhi * Math.cos(dLon);
        // atan2 keeps the angle accurate near the centre and the antipode, where acos is not.
        double c = Math.atan2(Math.hypot(east, north), cosC);
        double theta = Math.atan2(east, north);
        out[0] = EARTH_RADIUS_KM * c * Math.sin(theta);
        out[1] = EARTH_RADIUS_KM * c * Math.cos(theta);
    }

    /**
     * Writes {lat, lon} in degrees (lon in -180..180) for a map point in km into {@code out}.
     * Returns false, leaving {@code out} alone, for a point beyond the rim.
     */
    public boolean inverse(double x, double y, double[] out) {
        double rho = Math.hypot(x, y);
        if (rho > RIM_KM) return false;
        if (rho == 0) {
            out[0] = centerLat;
            out[1] = normalizeLon(centerLon);
            return true;
        }
        double c = rho / EARTH_RADIUS_KM;
        double theta = Math.atan2(x, y);
        double sinC = Math.sin(c), cosC = Math.cos(c);
        double sinPhi = cosC * sinLat0 + sinC * cosLat0 * Math.cos(theta);
        double phi = Math.asin(Math.max(-1, Math.min(1, sinPhi)));
        double lon = centerLon + Math.toDegrees(Math.atan2(Math.sin(theta) * sinC * cosLat0,
                cosC - sinLat0 * sinPhi));
        out[0] = Math.toDegrees(phi);
        out[1] = normalizeLon(lon);
        return true;
    }

    /** Great-circle distance from the centre in km. */
    public double distanceKm(double lat, double lon) {
        return Geodesy.distanceKm(centerLat, centerLon, lat, lon);
    }

    /** Initial great-circle heading from the centre, 0-360 degrees clockwise from north. */
    public double bearingDeg(double lat, double lon) {
        return Geodesy.bearingDeg(centerLat, centerLon, lat, lon);
    }

    static double normalizeLon(double lon) {
        double wrapped = ((lon + 180) % 360 + 360) % 360 - 180;
        return wrapped == -180 && lon > 0 ? 180 : wrapped;
    }
}
