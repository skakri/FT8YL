package radio.yl3ask.ft8yl.maidenhead;

/**
 * Immutable latitude/longitude in degrees. Normalised like the Google Maps class it replaces:
 * latitude is clamped to [-90, 90] and longitude wrapped into [-180, 180).
 */
public final class LatLng {
    public final double latitude;
    public final double longitude;

    public LatLng(double latitude, double longitude) {
        this.latitude = Math.max(-90.0, Math.min(90.0, latitude));
        this.longitude = -180.0 <= longitude && longitude < 180.0
                ? longitude : ((longitude - 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
    }

    @Override public String toString() { return "lat/lng: (" + latitude + "," + longitude + ")"; }
}
