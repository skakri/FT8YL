package radio.yl3ask.ft8yl.map;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Azimuthal equidistant map centred on the QTH: a straight line from the centre is the
 * great-circle path, its angle the beam heading and its length the distance. The base map comes
 * from a {@link MapSource}; rings, headings and the QTH are drawn on top.
 */
public class AzimuthalMapView extends View {
    private static final int RING_STEP_KM = 1_000;
    private static final int HEADING_STEP_DEG = 30;

    private final Paint outside = new Paint();
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint qth = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    private AzimuthalProjection projection;
    private MapSource source;
    private String qthLabel = "";

    public AzimuthalMapView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        outside.setColor(MapColors.OUTSIDE);
        rim.setColor(MapColors.RIM);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(1.5f * density);
        ring.setColor(MapColors.RING);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(density);
        ring.setPathEffect(new DashPathEffect(new float[]{4 * density, 4 * density}, 0));
        label.setColor(MapColors.LABEL);
        label.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
        label.setTextAlign(Paint.Align.CENTER);
        qth.setColor(MapColors.QTH);
        source = new PlainSource();
    }

    /** Centres the map on a point in degrees; {@code name} labels the centre (e.g. the grid). */
    public void setCenter(double lat, double lon, String name) {
        if (projection == null || projection.centerLat() != lat || projection.centerLon() != lon) {
            projection = new AzimuthalProjection(lat, lon);
        }
        qthLabel = name == null ? "" : name;
        invalidate();
    }

    public void setSource(MapSource source) {
        this.source = source;
        invalidate();
    }

    public MapSource getSource() {
        return source;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRect(0, 0, getWidth(), getHeight(), outside);
        if (projection == null) return;
        float margin = 18 * density;
        float radius = Math.max(1, Math.min(getWidth(), getHeight()) / 2f - margin);
        MapFrame frame = new MapFrame(projection, getWidth() / 2f, getHeight() / 2f,
                (float) (radius / AzimuthalProjection.RIM_KM));
        source.draw(canvas, frame);
        drawGrid(canvas, frame);
    }

    private void drawGrid(Canvas canvas, MapFrame frame) {
        float cx = frame.centerX, cy = frame.centerY, rimPx = frame.rimPx();
        for (int km = RING_STEP_KM; km < AzimuthalProjection.RIM_KM; km += RING_STEP_KM) {
            float r = km * frame.pxPerKm;
            canvas.drawCircle(cx, cy, r, ring);
            if (km % 5_000 == 0) canvas.drawText(km / 1000 + "k km", cx, cy - r - 2 * density, label);
        }
        for (int deg = 0; deg < 360; deg += HEADING_STEP_DEG) {
            double a = Math.toRadians(deg);
            float sx = (float) Math.sin(a), sy = (float) -Math.cos(a);
            canvas.drawLine(cx, cy, cx + sx * rimPx, cy + sy * rimPx, ring);
            String text = deg == 0 ? "N" : deg == 90 ? "E" : deg == 180 ? "S" : deg == 270 ? "W" : String.valueOf(deg);
            float lr = rimPx + 9 * density;
            canvas.drawText(text, cx + sx * lr, cy + sy * lr + label.getTextSize() / 3, label);
        }
        canvas.drawCircle(cx, cy, rimPx, rim);
        canvas.drawCircle(cx, cy, 4 * density, qth);
        canvas.drawText(qthLabel, cx, cy + 16 * density, label);
    }
}
