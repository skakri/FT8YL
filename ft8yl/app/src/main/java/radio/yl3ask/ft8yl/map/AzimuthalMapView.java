package radio.yl3ask.ft8yl.map;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import radio.yl3ask.ft8yl.propagation.SporadicE;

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
    private int rightInset, bottomInset;
    private MapFrame frame;
    // Day/night shading over the km plane, recomputed each minute and when the centre moves.
    private static final int SHADE_SIZE = 160;
    private static final long SHADE_REFRESH_MS = 60_000;
    private boolean dayNight = true;
    private Bitmap shade;
    private AzimuthalProjection shadeFor;
    private ExecutorService geography;
    private Future<?> outlineTask, shadeTask;
    private long shadeGeneration;
    private final Paint shadePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix shadeMatrix = new Matrix();
    private final Path disc = new Path();
    private final Runnable shadeTick = this::prepareShade;
    // An extra cell layer in the same layout (e.g. the MUF overlay), valid for one projection.
    private Bitmap forecast, cells;
    private AzimuthalProjection cellsFor;
    private float cellsLeftKm, cellsTopKm, cellsKm; // the layer's west and north edges, and cell size
    private Runnable onViewportSettled;
    private final Runnable viewportSettled = () -> { if (onViewportSettled != null) onViewportSettled.run(); };
    private Bitmap aurora;
    private SporadicE sporadicE;
    private double dialMhz;
    private final Paint esPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] esPoint = new float[2];
    private Runnable onProjectionChanged;
    private final String[] legend = new String[4];
    private final Paint legendBubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Top of the legend in the last frame; ring labels below it would be hidden. */
    private float legendTop = Float.MAX_VALUE;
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
        labelBackground.setColor(0xb0101820);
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
                viewportChanged();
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
            aurora = null;
            legend[2] = null;
            if (onProjectionChanged != null) onProjectionChanged.run();
            prepareOutlines();
            prepareShade();
            picked = null;
        }
        qthLabel = name == null ? "" : name;
        invalidate();
    }

    public void setSource(MapSource source) {
        this.source = source;
        prepareOutlines();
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
        if (dayNight == on) return;
        dayNight = on;
        prepareShade();
        invalidate();
    }

    public boolean isDayNight() {
        return dayNight;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        geography = Executors.newSingleThreadExecutor(r -> new Thread(r, "map-geography"));
        prepareOutlines();
        prepareShade();
    }

    private void prepareOutlines() {
        if (outlineTask != null) outlineTask.cancel(true);
        if (geography == null || projection == null || !(source instanceof OutlineSource)) return;
        OutlineSource outlines = (OutlineSource) source;
        AzimuthalProjection center = projection;
        outlineTask = geography.submit(() -> {
            outlines.prepare(center);
            if (!Thread.currentThread().isInterrupted()) postInvalidate();
        });
    }

    private void prepareShade() {
        long ticket = ++shadeGeneration;
        removeCallbacks(shadeTick);
        if (shadeTask != null) shadeTask.cancel(true);
        if (geography == null || projection == null || !dayNight) return;
        AzimuthalProjection center = projection;
        shadeTask = geography.submit(() -> {
            int[] pixels = new int[SHADE_SIZE * SHADE_SIZE];
            NightShade.compute(center, Sun.subsolarPoint(System.currentTimeMillis()), SHADE_SIZE, pixels);
            if (Thread.currentThread().isInterrupted()) return;
            Bitmap next = Bitmap.createBitmap(pixels, SHADE_SIZE, SHADE_SIZE, Bitmap.Config.ARGB_8888);
            post(() -> {
                if (ticket != shadeGeneration) return;
                shade = next;
                shadeFor = center;
                invalidate();
                postDelayed(shadeTick, SHADE_REFRESH_MS);
            });
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        shadeGeneration++;
        geography.shutdownNow();
        geography = null;
        removeCallbacks(shadeTick);
        removeCallbacks(viewportSettled);
        super.onDetachedFromWindow();
    }

    public AzimuthalProjection getProjection() {
        return projection;
    }

    /** The entire disc stays available while a zoomed window is being computed. */
    public void setForecast(@Nullable int[] argb, int size, @Nullable AzimuthalProjection forProjection) {
        forecast = argb == null ? null : Bitmap.createBitmap(argb, size, size, Bitmap.Config.ARGB_8888);
        cellsFor = forProjection;
        cells = null;
        invalidate();
    }

    public void setForecastDetail(@Nullable int[] argb, int width, int height, float leftKm, float topKm, float cellKm) {
        if (argb == null) {
            cells = null;
        } else {
            if (cells == null || cells.getWidth() != width || cells.getHeight() != height)
                cells = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            cells.setPixels(argb, 0, width, 0, 0, width, height);
        }
        cellsLeftKm = leftKm;
        cellsTopKm = topKm;
        cellsKm = cellKm;
        invalidate();
    }

    /** Uncovered viewport in km as center X, center Y, width and height. */
    @Nullable
    public float[] visibleKm() {
        if (frame == null || frame.pxPerKm <= 0 || getHeight() == 0) return null;
        return new float[]{(middleX() - frame.centerX) / frame.pxPerKm,
                (frame.centerY - middleY()) / frame.pxPerKm,
                visibleWidth() / frame.pxPerKm, visibleHeight() / frame.pxPerKm};
    }

    /** Called once zooming and panning have paused, e.g. to recompute a cell layer for the new view. */
    public void setOnViewportSettled(@Nullable Runnable listener) {
        onViewportSettled = listener;
    }

    private void viewportChanged() {
        removeCallbacks(viewportSettled);
        postDelayed(viewportSettled, 120);
    }

    public void setOnProjectionChanged(@Nullable Runnable listener) {
        onProjectionChanged = listener;
    }

    public boolean hasAurora() { return aurora != null; }

    public void setAurora(@Nullable int[] pixels, int size) {
        aurora = pixels == null ? null : Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
        invalidate();
    }

    public void setSporadicE(@Nullable SporadicE observations, double mhz) {
        sporadicE = observations;
        dialMhz = mhz;
        invalidate();
    }

    /** Bottom legend slots for MUF, spots, aurora and Sporadic E. */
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
        viewportChanged();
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
        float usable = Math.min(visibleWidth(), visibleHeight()) - 2 * 48 * density;
        double spanKm = Math.max(Math.max(maxX - minX, maxY - minY), 200);
        float pxPerKmAtZoom1 = (float) (baseRadius() / AzimuthalProjection.RIM_KM);
        zoom = (float) Math.max(1, Math.min(MAX_ZOOM, usable / (spanKm * pxPerKmAtZoom1)));
        float pxPerKm = pxPerKmAtZoom1 * zoom;
        panX = (float) (-(minX + maxX) / 2 * pxPerKm);
        panY = (float) ((minY + maxY) / 2 * pxPerKm);
        clampPan();
        invalidate();
        viewportChanged();
    }

    // Pan as a fraction of the projected radius, independent of screen size and orientation.
    public void saveViewport(SharedPreferences prefs) {
        if (projection == null || getWidth() == 0) return;
        float radius = baseRadius() * zoom;
        prefs.edit().putString("mapCenter", qthLabel).putFloat("mapZoom", zoom)
                .putFloat("mapX", panX / radius).putFloat("mapY", panY / radius).apply();
    }

    public void restoreViewport(SharedPreferences prefs) {
        if (projection == null || !qthLabel.equals(prefs.getString("mapCenter", null))) return;
        addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                  int oldL, int oldT, int oldR, int oldB) {
                if (r <= l || b <= t) return;
                removeOnLayoutChangeListener(this);
                zoom = Math.max(1, Math.min(MAX_ZOOM, prefs.getFloat("mapZoom", 1)));
                float radius = baseRadius() * zoom;
                panX = prefs.getFloat("mapX", 0) * radius;
                panY = prefs.getFloat("mapY", 0) * radius;
                clampPan();
                invalidate();
            }
        });
    }

    /** Back to the QTH in the middle of the view, keeping the zoom. */
    public void recenter() {
        panX = 0;
        panY = 0;
        invalidate();
        viewportChanged();
    }

    @SuppressLint("ClickableViewAccessibility") // a map: taps are positions, not a click action
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        if (!scaleDetector.isInProgress()) gestureDetector.onTouchEvent(event);
        return true;
    }

    /** Pixels along the right and bottom edges covered by another view (the tracker's message list). */
    public void setInsets(int right, int bottom) {
        right = Math.max(0, right);
        bottom = Math.max(0, bottom);
        if (right == rightInset && bottom == bottomInset) return;
        rightInset = right;
        bottomInset = bottom;
        clampPan();
        invalidate();
        viewportChanged();
    }

    private float visibleWidth() {
        return Math.max(1, getWidth() - rightInset);
    }

    private float visibleHeight() {
        return Math.max(1, getHeight() - bottomInset);
    }

    /** The middle of the uncovered part, where the map is centred. */
    private float middleX() {
        return visibleWidth() / 2f;
    }

    private float middleY() {
        return visibleHeight() / 2f;
    }

    private float baseRadius() {
        return Math.max(1, Math.min(visibleWidth(), visibleHeight()) / 2f - 18 * density);
    }

    private void zoomAround(float x, float y, float factor) {
        float next = Math.max(1, Math.min(MAX_ZOOM, zoom * factor));
        float applied = next / zoom;
        // Keep the map point under the fingers where it is.
        float cx = middleX() + panX, cy = middleY() + panY;
        panX = x - middleX() - (x - cx) * applied;
        panY = y - middleY() - (y - cy) * applied;
        zoom = next;
        clampPan();
        invalidate();
        viewportChanged();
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
        if (frame == null || frame.projection != projection) {
            removeCallbacks(viewportSettled);
            post(viewportSettled);
        }
        frame = new MapFrame(projection, middleX() + panX, middleY() + panY,
                (float) (baseRadius() * zoom / AzimuthalProjection.RIM_KM));
        source.draw(canvas, frame);
        if (dayNight) drawShade(canvas, frame);
        if (forecast != null && cellsFor == projection) drawForecast(canvas, frame);
        if (aurora != null) {
            float rim = (float) AzimuthalProjection.RIM_KM;
            drawCells(canvas, frame, aurora, -rim, rim, 2 * rim / aurora.getWidth());
        }
        drawGrid(canvas, frame);
        if (sporadicE != null) drawEs(canvas, frame);
        if (overlay != null) overlay.draw(canvas, frame);
        drawQth(canvas, frame);
        drawPicked(canvas, frame);
        drawLegend(canvas);
    }

    private void drawLegend(Canvas canvas) {
        float pad = 6 * density, maxWidth = visibleWidth() - getPaddingRight() - 16 * density - 2 * pad;
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String line : legend) if (line != null && !line.isEmpty()) wrap(line, maxWidth, lines);
        if (lines.isEmpty()) {
            legendTop = Float.MAX_VALUE;
            return;
        }
        float lineHeight = label.getTextSize() * 1.25f, width = 0;
        for (String line : lines) width = Math.max(width, label.measureText(line));
        width += 2 * pad;
        float height = lines.size() * lineHeight + 2 * pad - (lineHeight - label.getTextSize());
        // Right and bottom padding stay clear for the controls on those edges (the list's open and close buttons).
        float left = 8 * density, top = visibleHeight() - getPaddingBottom() - height - 8 * density;
        legendTop = top;
        legendBubble.setColor(0xd0101820);
        canvas.drawRoundRect(new RectF(left, top, left + width, top + height), 6 * density, 6 * density, legendBubble);
        Paint.Align align = label.getTextAlign();
        label.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < lines.size(); i++) {
            canvas.drawText(lines.get(i), left + pad, top + pad + i * lineHeight + label.getTextSize() * 0.85f, label);
        }
        label.setTextAlign(align);
    }

    /** Word-wraps {@code text} to {@code maxWidth} pixels of the label font. */
    private void wrap(String text, float maxWidth, java.util.List<String> out) {
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && label.measureText(candidate) > maxWidth) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (line.length() > 0) out.add(line.toString());
    }

    private void drawShade(Canvas canvas, MapFrame frame) {
        if (shade == null || shadeFor != projection) return;
        float rim = (float) AzimuthalProjection.RIM_KM;
        drawCells(canvas, frame, shade, -rim, rim, 2 * rim / SHADE_SIZE);
    }

    private void drawForecast(Canvas canvas, MapFrame frame) {
        float rim = (float) AzimuthalProjection.RIM_KM;
        if (cells != null) {
            // Closed cells are transparent. Exclude the entire patch to avoid showing stale
            // colours through them or applying the tint twice over open cells.
            float left = frame.centerX + cellsLeftKm * frame.pxPerKm;
            float top = frame.centerY - cellsTopKm * frame.pxPerKm;
            float scale = cellsKm * frame.pxPerKm;
            canvas.save();
            canvas.clipOutRect(left, top, left + cells.getWidth() * scale, top + cells.getHeight() * scale);
        }
        drawCells(canvas, frame, forecast, -rim, rim, 2 * rim / forecast.getWidth());
        if (cells != null) {
            canvas.restore();
            drawCells(canvas, frame, cells, cellsLeftKm, cellsTopKm, cellsKm);
        }
    }

    /** A grid of square cells on the km plane, smoothed and clipped to the disc. */
    private void drawCells(Canvas canvas, MapFrame frame, Bitmap grid, float leftKm, float topKm, float cellKm) {
        // Bitmap pixels to km (rows from north), then km to the screen.
        shadeMatrix.setScale(cellKm, -cellKm);
        shadeMatrix.postTranslate(leftKm, topKm);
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
            if (km % labelStep == 0) { // on the south side, clear of the controls along the top
                String text = km >= 1000 && km % 1000 == 0 ? km / 1000 + "k km" : km + " km";
                float half = label.measureText(text) / 2 + 3 * density, y = cy + r + label.getTextSize() * 0.35f;
                if (y + 3 * density > legendTop) continue;
                canvas.drawRoundRect(new RectF(cx - half, y - label.getTextSize(), cx + half, y + 3 * density),
                        4 * density, 4 * density, labelBackground);
                canvas.drawText(text, cx, y, label);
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
    }

    /** Our grid, over everything drawn on the map. */
    private void drawQth(Canvas canvas, MapFrame frame) {
        float cx = frame.centerX, cy = frame.centerY;
        canvas.drawCircle(cx, cy, 4 * density, qth);
        float half = label.measureText(qthLabel) / 2 + 3 * density, y = cy + 17 * density;
        canvas.drawRoundRect(new RectF(cx - half, y - label.getTextSize(), cx + half, y + 3 * density),
                4 * density, 4 * density, labelBackground);
        canvas.drawText(qthLabel, cx, y, label);
    }

    private void drawEs(Canvas canvas, MapFrame frame) {
        float radius = Math.max(4 * density, 200 * frame.pxPerKm);
        for (int i = 0; i < sporadicE.size(); i++) {
            frame.toScreen(sporadicE.latitude(i), sporadicE.longitude(i), esPoint);
            boolean active = dialMhz > 0 && sporadicE.muf(i) >= dialMhz;
            esPaint.setStyle(Paint.Style.FILL);
            esPaint.setColor(active ? 0x660cbbda : 0x66482b75);
            canvas.drawCircle(esPoint[0], esPoint[1], radius, esPaint);
            esPaint.setStyle(Paint.Style.STROKE);
            esPaint.setStrokeWidth(density * (active ? 2 : 1));
            esPaint.setColor(active ? 0xff50f1ff : 0xffb9a2ff);
            canvas.drawCircle(esPoint[0], esPoint[1], radius, esPaint);
        }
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
        double es = sporadicE == null ? Double.NaN : sporadicE.estimate(projection, picked[0], picked[1]);
        String extra = Double.isFinite(es) ? String.format(Locale.US, "Es MUF ≈ %.1f MHz", es) : "";
        float width = Math.max(label.measureText(text), label.measureText(extra)) + 16 * density;
        float line = label.getTextSize() * 1.25f;
        float height = label.getTextSize() + 12 * density + (extra.isEmpty() ? 0 : line);
        float left = Math.max(4 * density, Math.min(getWidth() - width - 4 * density, at[0] - width / 2));
        float top = at[1] - height - 10 * density;
        if (top < 4 * density) top = at[1] + 10 * density;
        canvas.drawRoundRect(new RectF(left, top, left + width, top + height), 6 * density, 6 * density, bubble);
        float baseline = top + 6 * density + label.getTextSize() * 0.83f;
        canvas.drawText(text, left + width / 2, baseline, label);
        if (!extra.isEmpty()) canvas.drawText(extra, left + width / 2, baseline + line, label);
    }
}
