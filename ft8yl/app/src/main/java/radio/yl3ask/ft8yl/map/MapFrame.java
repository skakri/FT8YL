package radio.yl3ask.ft8yl.map;

import android.graphics.Matrix;

/** One drawing of the map: its projection and where its km plane lands on screen. */
public final class MapFrame {
    public final AzimuthalProjection projection;
    public final float centerX;
    public final float centerY;
    public final float pxPerKm;
    /** Map km (x east, y north) to screen pixels (y down). */
    public final Matrix kmToScreen = new Matrix();
    private final double[] km = new double[2];

    public MapFrame(AzimuthalProjection projection, float centerX, float centerY, float pxPerKm) {
        this.projection = projection;
        this.centerX = centerX;
        this.centerY = centerY;
        this.pxPerKm = pxPerKm;
        kmToScreen.setScale(pxPerKm, -pxPerKm);
        kmToScreen.postTranslate(centerX, centerY);
    }

    public float rimPx() {
        return (float) (AzimuthalProjection.RIM_KM * pxPerKm);
    }

    /** The point {lat, lon} under a screen position; false beyond the rim. */
    public boolean fromScreen(float x, float y, double[] out) {
        return projection.inverse((x - centerX) / pxPerKm, (centerY - y) / pxPerKm, out);
    }

    /** Screen position {x, y} of a point in degrees. */
    public void toScreen(double lat, double lon, float[] out) {
        projection.forward(lat, lon, km);
        out[0] = (float) (centerX + km[0] * pxPerKm);
        out[1] = (float) (centerY - km[1] * pxPerKm);
    }
}
