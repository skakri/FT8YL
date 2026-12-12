package radio.yl3ask.ft8yl.map;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Azimuthal equidistant map centred on the QTH: a straight line from the centre is the
 * great-circle path, its angle the beam heading and its length the distance. The base map comes
 * from a {@link MapSource}; rings, headings and the QTH are drawn on top.
 *
 * <p>Pinch to zoom, drag to pan, double-tap to zoom in, long-press for the heading, distance and
 * grid of a point; a tap clears that readout and is passed to {@link OnMapTapListener}.
 */
public class AzimuthalMapView extends View {
    /** A tap on the map at a point in degrees, at screen position x, y. */
    public interface OnMapTapListener {
        void onMapTap(double lat, double lon, float x, float y);
    }

    private static final int HEADING_STEP_DEG = 30;
    private static final float MAX_ZOOM = 60;
    private static final int[] RING_STEPS_KM = {100, 200, 500, 1000, 2000, 5000};

    private final Paint outside = new Paint();
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint qth = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pickLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private AzimuthalProjection projection;
    private MapSource source;
    private String qthLabel = "";
    private OnMapTapListener tapListener;
    private MapOverlay overlay;
    /** Zoom over the whole-world view, and the map centre's offset from the view centre in px. */
    private float zoom = 1, panX, panY;
    private MapFrame frame;
    // Day/night shading over the km plane, recomputed each minute and when the centre moves.
    private static final int SHADE_SIZE = 160;
    private static final long SHADE_REFRESH_MS = 60_000;
    private boolean dayNight = true;
    private Bitmap shade;
    private AzimuthalProjection shadeFor;
    private long shadeAt;
    private final int[] shadePixels = new int[SHADE_SIZE * SHADE_SIZE];
    private final Paint shadePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix shadeMatrix = new Matrix();
    private final Path disc = new Path();
    private final Runnable shadeTick = this::invalidate;
    // An extra cell layer in the same layout (e.g. the MUF overlay), valid for one projection.
    private Bitmap cells;
    private AzimuthalProjection cellsFor;
    private final String[] legend = new String[2];
    private final Paint legendBubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double[] picked; // long-pressed point {lat, lon}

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
        pickLine.setColor(MapColors.QTH);
        pickLine.setStyle(Paint.Style.STROKE);
        pickLine.setStrokeWidth(1.5f * density);
        bubble.setColor(0xe0101820);
        source = new PlainSource();
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(@NonNull ScaleGestureDetector detector) {
                zoomAround(detector.getFocusX(), detector.getFocusY(), detector.getScaleFactor());
                return true;
            }
        });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(@NonNull MotionEvent e) { return true; }

            @Override public boolean onScroll(@Nullable MotionEvent e1, @NonNull MotionEvent e2, float dx, float dy) {
                panX -= dx;
                panY -= dy;
                clampPan();
                invalidate();
                return true;
            }

            @Override public boolean onDoubleTap(@NonNull MotionEvent e) {
                zoomAround(e.getX(), e.getY(), 2);
                return true;
            }

            @Override public void onLongPress(@NonNull MotionEvent e) {
                double[] point = new double[2];
                if (frame != null && frame.fromScreen(e.getX(), e.getY(), point)) {
                    picked = point;
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                    invalidate();
                }
            }

            @Override public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (picked != null) {
                    picked = null;
                    invalidate();
                    return true;
                }
                double[] point = new double[2];
                if (tapListener != null && frame != null && frame.fromScreen(e.getX(), e.getY(), point)) {
                    tapListener.onMapTap(point[0], point[1], e.getX(), e.getY());
                }
                return true;
            }
        });
    }

    /** Centres the map on a point in degrees; {@code name} labels the centre (e.g. the grid). */
    public void setCenter(double lat, double lon, String name) {
        if (projection == null || projection.centerLat() != lat || projection.centerLon() != lon) {
            projection = new AzimuthalProjection(lat, lon);
            picked = null;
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

    public void setOnMapTapListener(OnMapTapListener listener) {
        tapListener = listener;
    }

    /** Shades night and twilight by the sun's position; on by default. */
    public void setDayNight(boolean on) {
        dayNight = on;
        invalidate();
    }

    public boolean isDayNight() {
        return dayNight;
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(shadeTick);
        super.onDetachedFromWindow();
    }

    public AzimuthalProjection getProjection() {
        return projection;
    }

    /**
     * Shades cells in the night shade's layout (rim to rim, rows from north) computed for
     * {@code forProjection}; dropped when the map is centred elsewhere. Null removes it.
     */
    public void setCellLayer(@Nullable int[] argb, int size, @Nullable AzimuthalProjection forProjection) {
        if (argb == null) {
            cells = null;
        } else {
            if (cells == null || cells.getWidth() != size) cells = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            cells.setPixels(argb, 0, size, 0, 0, size, size);
        }
        cellsFor = forProjection;
        invalidate();
    }

    /** Line 0 or 1 at the bottom of the map, explaining an overlay; null hides it. */
    public void setLegend(int line, @Nullable String text) {
        legend[line] = text;
        invalidate();
    }

    public void setOverlay(MapOverlay overlay) {
        this.overlay = overlay;
        invalidate();
    }

    /** The last drawn frame, for placing things over the map; null before the first draw. */
    @Nullable
    public MapFrame getFrame() {
        return frame;
    }

    /** Puts a point in degrees in the middle of the view at {@code zoom} (1 shows the whole world). */
    public void showPoint(double lat, double lon, float zoom) {
        if (projection == null || getWidth() == 0) return;
        double[] km = new double[2];
        projection.forward(lat, lon, km);
        this.zoom = Math.max(1, Math.min(MAX_ZOOM, zoom));
        float pxPerKm = (float) (baseRadius() * this.zoom / AzimuthalProjection.RIM_KM);
        panX = (float) (-km[0] * pxPerKm);
        panY = (float) (km[1] * pxPerKm);
        clampPan();
        invalidate();
    }

    /** Zooms and pans so that all points {lat, lon} fit in the view with a margin. */
    public void fit(double[][] points) {
        if (projection == null || points.length == 0 || getWidth() == 0) return;
        double[] km = new double[2];
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (double[] p : points) {
            projection.forward(p[0], p[1], km);
            minX = Math.min(minX, km[0]); maxX = Math.max(maxX, km[0]);
            minY = Math.min(minY, km[1]); maxY = Math.max(maxY, km[1]);
        }
        float usable = Math.min(getWidth(), getHeight()) - 2 * 48 * density;
        double spanKm = Math.max(Math.max(maxX - minX, maxY - minY), 200);
        float pxPerKmAtZoom1 = (float) (baseRadius() / AzimuthalProjection.RIM_KM);
        zoom = (float) Math.max(1, Math.min(MAX_ZOOM, usable / (spanKm * pxPerKmAtZoom1)));
        float pxPerKm = pxPerKmAtZoom1 * zoom;
        panX = (float) (-(minX + maxX) / 2 * pxPerKm);
        panY = (float) ((minY + maxY) / 2 * pxPerKm);
        clampPan();
        invalidate();
    }

    /** Back to the QTH in the middle of the view, keeping the zoom. */
    public void recenter() {
        panX = 0;
        panY = 0;
        invalidate();
    }

    @SuppressLint("ClickableViewAccessibility") // a map: taps are positions, not a click action
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        if (!scaleDetector.isInProgress()) gestureDetector.onTouchEvent(event);
        return true;
    }

    private float baseRadius() {
        return Math.max(1, Math.min(getWidth(), getHeight()) / 2f - 18 * density);
    }

    private void zoomAround(float x, float y, float factor) {
        float next = Math.max(1, Math.min(MAX_ZOOM, zoom * factor));
        float applied = next / zoom;
        // Keep the map point under the fingers where it is.
        float cx = getWidth() / 2f + panX, cy = getHeight() / 2f + panY;
        panX = x - getWidth() / 2f - (x - cx) * applied;
        panY = y - getHeight() / 2f - (y - cy) * applied;
        zoom = next;
        clampPan();
        invalidate();
    }

    /** The disc must stay on screen: its centre never leaves the rim's reach of the view centre. */
    private void clampPan() {
        float limit = baseRadius() * zoom;
        float distance = (float) Math.hypot(panX, panY);
        if (distance > limit) {
            panX *= limit / distance;
            panY *= limit / distance;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        canvas.drawRect(0, 0, getWidth(), getHeight(), outside);
        if (projection == null) return;
        frame = new MapFrame(projection, getWidth() / 2f + panX, getHeight() / 2f + panY,
                (float) (baseRadius() * zoom / AzimuthalProjection.RIM_KM));
        source.draw(canvas, frame);
        if (dayNight) drawShade(canvas, frame);
        if (cells != null && cellsFor == projection) drawCells(canvas, frame, cells);
        drawGrid(canvas, frame);
        if (overlay != null) overlay.draw(canvas, frame);
        drawPicked(canvas, frame);
        drawLegend(canvas);
    }

    private void drawLegend(Canvas canvas) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String line : legend) if (line != null && !line.isEmpty()) lines.add(line);
        if (lines.isEmpty()) return;
        float pad = 6 * density, lineHeight = label.getTextSize() * 1.25f, width = 0;
        for (String line : lines) width = Math.max(width, label.measureText(line));
        width += 2 * pad;
        float height = lines.size() * lineHeight + 2 * pad - (lineHeight - label.getTextSize());
        float left = 8 * density, top = getHeight() - height - 8 * density;
        legendBubble.setColor(0xd0101820);
        canvas.drawRoundRect(new RectF(left, top, left + width, top + height), 6 * density, 6 * density, legendBubble);
        Paint.Align align = label.getTextAlign();
        label.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < lines.size(); i++) {
            canvas.drawText(lines.get(i), left + pad, top + pad + i * lineHeight + label.getTextSize() * 0.85f, label);
        }
        label.setTextAlign(align);
    }

    private void drawShade(Canvas canvas, MapFrame frame) {
        long now = System.currentTimeMillis();
        if (shade == null || shadeFor != projection || now - shadeAt >= SHADE_REFRESH_MS) {
            NightShade.compute(projection, Sun.subsolarPoint(now), SHADE_SIZE, shadePixels);
            if (shade == null) shade = Bitmap.createBitmap(SHADE_SIZE, SHADE_SIZE, Bitmap.Config.ARGB_8888);
            shade.setPixels(shadePixels, 0, SHADE_SIZE, 0, 0, SHADE_SIZE, SHADE_SIZE);
            shadeFor = projection;
            shadeAt = now;
            removeCallbacks(shadeTick);
            postDelayed(shadeTick, SHADE_REFRESH_MS);
        }
        drawCells(canvas, frame, shade);
    }

    /** A square grid of cells over the km plane, rim to rim, smoothed and clipped to the disc. */
    private void drawCells(Canvas canvas, MapFrame frame, Bitmap grid) {
        // Bitmap pixels to km (rows from north), then km to the screen.
        float cellKm = (float) (2 * AzimuthalProjection.RIM_KM / grid.getWidth());
        shadeMatrix.setScale(cellKm, -cellKm);
        shadeMatrix.postTranslate((float) -AzimuthalProjection.RIM_KM, (float) AzimuthalProjection.RIM_KM);
        shadeMatrix.postConcat(frame.kmToScreen);
        disc.rewind();
        disc.addCircle(frame.centerX, frame.centerY, frame.rimPx(), Path.Direction.CW);
        canvas.save();
        canvas.clipPath(disc);
        canvas.drawBitmap(grid, shadeMatrix, shadePaint);
        canvas.restore();
    }

    private void drawGrid(Canvas canvas, MapFrame frame) {
        float cx = frame.centerX, cy = frame.centerY, rimPx = frame.rimPx();
        int step = RING_STEPS_KM[RING_STEPS_KM.length - 1], labelStep = step;
        for (int candidate : RING_STEPS_KM) {
            if (candidate * frame.pxPerKm >= 16 * density) { step = candidate; break; }
        }
        for (int candidate : RING_STEPS_KM) {
            if (candidate >= step && candidate * frame.pxPerKm >= 70 * density) { labelStep = candidate; break; }
        }
        for (int km = step; km < AzimuthalProjection.RIM_KM; km += step) {
            float r = km * frame.pxPerKm;
            canvas.drawCircle(cx, cy, r, ring);
            if (km % labelStep == 0) {
                String text = km >= 1000 && km % 1000 == 0 ? km / 1000 + "k km" : km + " km";
                canvas.drawText(text, cx, cy - r - 2 * density, label);
            }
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

    private void drawPicked(Canvas canvas, MapFrame frame) {
        if (picked == null) return;
        float[] at = new float[2];
        frame.toScreen(picked[0], picked[1], at);
        canvas.drawLine(frame.centerX, frame.centerY, at[0], at[1], pickLine);
        canvas.drawCircle(at[0], at[1], 4 * density, qth);
        String grid = radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid.getGridSquare(
                new radio.yl3ask.ft8yl.maidenhead.LatLng(picked[0], picked[1]));
        String text = String.format(Locale.US, "%.0f°  %,.0f km  %s",
                projection.bearingDeg(picked[0], picked[1]), projection.distanceKm(picked[0], picked[1]), grid);
        float width = label.measureText(text) + 16 * density, height = label.getTextSize() + 12 * density;
        float left = Math.max(4 * density, Math.min(getWidth() - width - 4 * density, at[0] - width / 2));
        float top = at[1] - height - 10 * density;
        if (top < 4 * density) top = at[1] + 10 * density;
        canvas.drawRoundRect(new RectF(left, top, left + width, top + height), 6 * density, 6 * density, bubble);
        canvas.drawText(text, left + width / 2, top + height / 2 + label.getTextSize() / 3, label);
    }
}
