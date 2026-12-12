package radio.yl3ask.ft8yl.grid_tracker;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.log.QSLRecordStr;
import radio.yl3ask.ft8yl.maidenhead.LatLng;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.map.AzimuthalMapView;
import radio.yl3ask.ft8yl.map.AzimuthalProjection;
import radio.yl3ask.ft8yl.map.Geodesy;
import radio.yl3ask.ft8yl.map.MapFrame;
import radio.yl3ask.ft8yl.map.MapOverlay;

/**
 * The grid tracker on the azimuthal map: worked and heard grid squares, paths between stations
 * (straight from our grid, curved between others) and CQ markers.
 */
final class AzimuthalTrackerMap implements TrackerMap, MapOverlay {
    /** A step this long on the map wraps around the rim near the antipode; paths break there. */
    private static final double WRAP_KM = 4_000;

    static final class Square {
        final String grid;
        GridMode mode;
        String title, snippet, subDescription;

        Square(String grid, GridMode mode) {
            this.grid = grid;
            this.mode = mode;
            this.title = grid;
        }
    }

    static final class Station {
        final Ft8Message msg;
        final double lat, lon;

        Station(Ft8Message msg, double lat, double lon) {
            this.msg = msg;
            this.lat = lat;
            this.lon = lon;
        }
    }

    static final class PathLine {
        final double[] from, to; // {lat, lon}
        final Ft8Message msg;     // a decoded message, or
        final QSLRecordStr record; // a logged QSO
        boolean selected;

        PathLine(double[] from, double[] to, Ft8Message msg, QSLRecordStr record) {
            this.from = from;
            this.to = to;
            this.msg = msg;
            this.record = record;
        }
    }

    private final Context context;
    private final AzimuthalMapView view;
    private final float density;
    private final Map<String, Square> squares = new LinkedHashMap<>();
    private final List<PathLine> decodePaths = new ArrayList<>();
    private final List<PathLine> recordPaths = new ArrayList<>();
    private final List<Station> stations = new ArrayList<>();
    boolean showCQ = true, showQSX;
    ShowTipsMode tipsMode = ShowTipsMode.NEW;

    // Km-based paths for the current projection, rebuilt when the content changes.
    private AzimuthalProjection builtFor;
    private boolean dirty = true;
    private final Path[] squareFills = {new Path(), new Path(), new Path()}; // by GridMode
    private final Path squareEdges = new Path();
    private final Path decodeLines = new Path(), myLines = new Path(), historyLines = new Path(), selectedLines = new Path();
    private final Path screen = new Path();

    private final Paint[] squareFill = new Paint[3];
    private final Paint squareEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint decodeLine, myLine, historyLine, selectedLine;
    private final Drawable megaphone, megaphoneWorked, megaphoneWorkedElsewhere;

    AzimuthalTrackerMap(Context context, AzimuthalMapView view) {
        this.context = context;
        this.view = view;
        density = context.getResources().getDisplayMetrics().density;
        int[] fills = {R.color.tracker_sample_qsx_color, R.color.tracker_sample_qso_color, R.color.tracker_sample_qsl_color};
        for (int i = 0; i < 3; i++) {
            squareFill[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            squareFill[i].setColor(context.getColor(fills[i]));
        }
        squareEdge.setColor(context.getColor(R.color.osm_grid_out_line_color));
        squareEdge.setStyle(Paint.Style.STROKE);
        squareEdge.setStrokeWidth(0);
        decodeLine = line(R.color.tracker_line_color, 1.5f, true);
        myLine = line(R.color.tracker_in_my_line_color, 2f, true);
        historyLine = line(R.color.tracker_history_line_color, 1.5f, false);
        selectedLine = line(R.color.tracker_select_line_color, 3f, false);
        megaphone = icon(0);
        megaphoneWorked = icon(context.getColor(R.color.tracker_cq_marker_is_qso_color));
        megaphoneWorkedElsewhere = icon(context.getColor(R.color.tracker_cq_marker_other_is_qso_color));
        view.setOverlay(this);
    }

    private Paint line(int color, float widthDp, boolean dashed) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(context.getColor(color));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(widthDp * density);
        if (dashed) paint.setPathEffect(new DashPathEffect(new float[]{7 * density, 4 * density}, 0));
        return paint;
    }

    private Drawable icon(int tint) {
        Drawable d = context.getDrawable(R.drawable.lucide_megaphone).mutate();
        if (tint != 0) d.setColorFilter(tint, PorterDuff.Mode.SRC_ATOP);
        return d;
    }

    // ---- TrackerMap ----

    @Override
    public void initMap(String grid) {
        LatLng center = MaidenheadGrid.gridToLatLng(grid);
        if (center != null) view.setCenter(center.latitude, center.longitude, grid);
    }

    @Override
    public synchronized void addMessage(Ft8Message msg, DatabaseOpr db) {
        String grid = msg.getMaidenheadGrid(db);
        Square square = squareFor(grid);
        if (square != null) {
            square.snippet = msg.getMessageText();
            square.subDescription = String.format(java.util.Locale.US, "%d dBm , %.1f ms", msg.snr, msg.time_sec);
        }
        PathLine path = pathFor(msg, db);
        if (path != null) decodePaths.add(path);
        if (msg.checkIsCQ()) addStation(grid, msg);
        changed();
    }

    @Override
    public synchronized void addRecord(QSLRecordStr record) {
        Square square = squareFor(record.getGridsquare());
        if (square != null) square.mode = higher(square.mode, record.isQSL || record.isLotW_QSL ? GridMode.QSL : GridMode.QSO);
        double[] from = latLon(record.getGridsquare()), to = latLon(record.getMy_gridsquare());
        if (from != null && to != null) recordPaths.add(new PathLine(from, to, null, record));
        changed();
    }

    @Override
    public synchronized boolean markGrid(String grid, GridMode mode) {
        Square square = squares.get(grid);
        if (square == null) {
            if (latLon(grid) != null) squares.put(grid, new Square(grid, mode));
            changed();
            return false;
        }
        square.mode = higher(square.mode, mode);
        changed();
        return true;
    }

    @Override
    public synchronized void focusCq(Ft8Message msg, DatabaseOpr db) {
        Station station = stationFor(msg);
        if (station == null) station = addStation(msg.getMaidenheadGrid(db), msg);
        if (station == null) return;
        view.showPoint(station.lat, station.lon, 6);
        changed();
    }

    @Override
    public synchronized boolean focusPath(Ft8Message msg, DatabaseOpr db) {
        for (PathLine p : decodePaths) p.selected = false;
        PathLine path = pathFor(msg, db);
        if (path == null) return false;
        path.selected = true;
        decodePaths.add(path);
        view.fit(Geodesy.greatCircle(path.from[0], path.from[1], path.to[0], path.to[1], 16));
        changed();
        return true;
    }

    @Override
    public synchronized void clearDecodes() {
        decodePaths.clear();
        stations.clear();
        changed();
    }

    @Override public void hidePopups() { }
    @Override public void showPopups() { }
    @Override public void setShowCQ(boolean show) { showCQ = show; }
    @Override public void setShowQSX(boolean show) { showQSX = show; }
    @Override public void setShowTipsMode(ShowTipsMode mode) { tipsMode = mode; }
    @Override public void refresh() { view.postInvalidate(); }

    // ---- content ----

    private static GridMode higher(GridMode a, GridMode b) {
        return b.ordinal() > a.ordinal() ? b : a;
    }

    private Square squareFor(String grid) {
        if (grid == null || latLon(grid) == null) return null;
        Square square = squares.get(grid);
        if (square == null) squares.put(grid, square = new Square(grid, GridMode.QSX));
        return square;
    }

    private Station stationFor(Ft8Message msg) {
        for (Station s : stations) if (s.msg == msg) return s;
        return null;
    }

    private Station addStation(String grid, Ft8Message msg) {
        double[] at = latLon(grid);
        if (at == null) return null;
        Station station = new Station(msg, at[0], at[1]);
        stations.add(station);
        return station;
    }

    private PathLine pathFor(Ft8Message msg, DatabaseOpr db) {
        double[] from = latLon(msg.getMaidenheadGrid(db)), to = latLon(msg.getToMaidenheadGrid(db));
        if (from == null && msg.fromLatLng != null) from = new double[]{msg.fromLatLng.latitude, msg.fromLatLng.longitude};
        if (to == null && msg.toLatLng != null) to = new double[]{msg.toLatLng.latitude, msg.toLatLng.longitude};
        return from == null || to == null ? null : new PathLine(from, to, msg, null);
    }

    static double[] latLon(String grid) {
        if (grid == null || grid.isEmpty()) return null;
        LatLng ll = MaidenheadGrid.gridToLatLng(grid);
        return ll == null ? null : new double[]{ll.latitude, ll.longitude};
    }

    private void changed() {
        dirty = true;
        view.postInvalidate();
    }

    // ---- drawing ----

    @Override
    public void draw(Canvas canvas, MapFrame frame) {
        List<Station> visible;
        synchronized (this) {
            if (dirty || builtFor != frame.projection) rebuild(frame.projection);
            visible = showCQ ? new ArrayList<>(stations) : new ArrayList<>();
        }
        for (int i = 0; i < 3; i++) drawKm(canvas, frame, squareFills[i], squareFill[i]);
        drawKm(canvas, frame, squareEdges, squareEdge);
        drawKm(canvas, frame, historyLines, historyLine);
        drawKm(canvas, frame, decodeLines, decodeLine);
        drawKm(canvas, frame, myLines, myLine);
        drawKm(canvas, frame, selectedLines, selectedLine);
        float[] at = new float[2];
        int size = Math.round(22 * density);
        for (Station s : visible) {
            frame.toScreen(s.lat, s.lon, at);
            Drawable d = GeneralVariables.checkQSLCallsign_OtherBand(s.msg.callsignFrom) ? megaphoneWorkedElsewhere
                    : GeneralVariables.checkQSLCallsign(s.msg.callsignFrom) ? megaphoneWorked : megaphone;
            d.setBounds(Math.round(at[0] - size / 2f), Math.round(at[1] - size), Math.round(at[0] + size / 2f), Math.round(at[1]));
            d.draw(canvas);
        }
    }

    /** Km paths are moved to the screen, so dashes and widths stay in pixels at any zoom. */
    private void drawKm(Canvas canvas, MapFrame frame, Path km, Paint paint) {
        if (km.isEmpty()) return;
        km.transform(frame.kmToScreen, screen);
        canvas.drawPath(screen, paint);
    }

    private void rebuild(AzimuthalProjection projection) {
        for (Path p : squareFills) p.rewind();
        squareEdges.rewind();
        double[] km = new double[2];
        for (Square square : squares.values()) {
            LatLng[] corners = MaidenheadGrid.gridToPolygon(square.grid);
            if (corners == null || corners.length < 3) continue;
            Path fill = squareFills[square.mode.ordinal()];
            for (Path target : new Path[]{fill, squareEdges}) {
                for (int c = 0; c < corners.length; c++) {
                    LatLng a = corners[c], b = corners[(c + 1) % corners.length];
                    for (int s = 0; s < 4; s++) { // a square's edges are parallels and meridians, not great circles
                        double t = s / 4.0;
                        projection.forward(a.latitude + (b.latitude - a.latitude) * t,
                                a.longitude + (b.longitude - a.longitude) * t, km);
                        if (c == 0 && s == 0) target.moveTo((float) km[0], (float) km[1]);
                        else target.lineTo((float) km[0], (float) km[1]);
                    }
                }
                target.close();
            }
        }
        decodeLines.rewind();
        myLines.rewind();
        historyLines.rewind();
        selectedLines.rewind();
        for (PathLine p : recordPaths) addPath(projection, p, p.selected ? selectedLines : historyLines);
        for (PathLine p : decodePaths) {
            addPath(projection, p, p.selected ? selectedLines : p.msg.inMyCall() ? myLines : decodeLines);
        }
        builtFor = projection;
        dirty = false;
    }

    private static void addPath(AzimuthalProjection projection, PathLine line, Path target) {
        double degrees = Math.toDegrees(Geodesy.distanceKm(line.from[0], line.from[1], line.to[0], line.to[1])
                / AzimuthalProjection.EARTH_RADIUS_KM);
        double[][] points = Geodesy.greatCircle(line.from[0], line.from[1], line.to[0], line.to[1],
                Math.max(2, (int) Math.ceil(degrees / 2)));
        double[] km = new double[2];
        double prevX = 0, prevY = 0;
        for (int i = 0; i < points.length; i++) {
            projection.forward(points[i][0], points[i][1], km);
            if (i == 0 || Math.hypot(km[0] - prevX, km[1] - prevY) > WRAP_KM) target.moveTo((float) km[0], (float) km[1]);
            else target.lineTo((float) km[0], (float) km[1]);
            prevX = km[0];
            prevY = km[1];
        }
    }
}
