package radio.yl3ask.ft8yl.grid_tracker;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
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
 * The grid tracker's map, azimuthal and centred on our grid: worked and heard grid squares, paths between stations
 * (straight from our grid, curved between others) and sender dots, with the tracker's popups:
 * tapped, or opened by the tips mode, pinned to their point as the map moves.
 */
final class TrackerMap implements MapOverlay {
    /** A grid's state only ever rises: heard (QSX), worked (QSO), confirmed (QSL). */
    enum GridMode { QSX, QSO, QSL }

    /** Which popups open by themselves: all, only for new zones and unworked stations, or none. */
    enum ShowTipsMode { ALL, NEW, NONE }

    /** A step this long on the map wraps around the rim near the antipode; paths break there. */
    static final double WRAP_KM = 4_000;

    static final class Square {
        final String grid;
        GridMode mode;
        boolean drawn;
        boolean logged; // the texts below come from a logged contact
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

    /** A popup pinned to a point; lifted by {@code lift} px above it (a marker's height). */
    private static final class Popup {
        final View view;
        final double lat, lon;
        final float lift;

        Popup(View view, double lat, double lon, float lift) {
            this.view = view;
            this.lat = lat;
            this.lon = lon;
            this.lift = lift;
        }
    }

    private final Context context;
    private final AzimuthalMapView view;
    private final FrameLayout popupLayer;
    private final MainViewModel mainViewModel;
    private final List<Popup> popups = new ArrayList<>();
    private final float density;
    private final Map<String, Square> squares = new LinkedHashMap<>();
    private final List<PathLine> decodePaths = new ArrayList<>();
    // Received calls to us in this period, separate from the current transmission.
    private final Map<String, PathLine> myPaths = new LinkedHashMap<>();
    private PathLine transmission;
    private final List<PathLine> recordPaths = new ArrayList<>();
    private final List<Station> stations = new ArrayList<>();
    private boolean cqDots = true, qsoDots = true;
    boolean showCQ = true, showQSX;
    ShowTipsMode tipsMode = ShowTipsMode.NEW;

    // Km-based paths for the current projection, rebuilt when the content changes.
    private AzimuthalProjection builtFor;
    private boolean dirty = true;
    private final Path[] squarePaths = {new Path(), new Path(), new Path()}; // by GridMode
    private final Path squareEdges = new Path();
    private final Path decodeLines = new Path(), myLines = new Path(), historyLines = new Path(), selectedLines = new Path();
    private final Path screen = new Path();

    private final Paint[] squarePaint = new Paint[3];
    private final Paint squareEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint decodeLine, myLine, historyLine, selectedLine;
    private final PathFlowView flow;
    private final HashSet<String> directions = new HashSet<>();
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int cqColor, qsoColor;
    // PSK Reporter spots: where we, or senders around us, are heard; positions cached by locator.
    private static final long SPOT_FADE_S = 15 * 60;
    private List<radio.yl3ask.ft8yl.spots.Spot> spots = new ArrayList<>();
    private final Map<String, double[]> locators = new java.util.HashMap<>();
    private final Paint spotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spotEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Map scale from which spots show their strength: about 1,900 km across a phone. */
    private static final float SPOT_LABEL_DP_PER_KM = 0.2f;
    private final Paint spotText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final class SpotLabel {
        final RectF box; // pixels from the map centre
        final String text;

        SpotLabel(RectF box, String text) {
            this.box = box;
            this.text = text;
        }
    }

    // Kept until the spots, the centre or the zoom change.
    private final List<SpotLabel> spotLabels = new ArrayList<>();
    private List<radio.yl3ask.ft8yl.spots.Spot> labelledSpots;
    private AzimuthalProjection labelledFor;
    private float labelledScale;
    private final Paint spotTextBackground = new Paint(Paint.ANTI_ALIAS_FLAG);

    TrackerMap(Context context, AzimuthalMapView view, PathFlowView flow, FrameLayout popupLayer, MainViewModel mainViewModel) {
        this.context = context;
        this.view = view;
        this.popupLayer = popupLayer;
        this.mainViewModel = mainViewModel;
        density = context.getResources().getDisplayMetrics().density;
        int[] fills = {R.color.tracker_sample_qsx_color, R.color.tracker_sample_qso_color, R.color.tracker_sample_qsl_color};
        for (int i = 0; i < 3; i++) {
            squarePaint[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            squarePaint[i].setColor(context.getColor(fills[i]));
        }
        // Heard is only an outline; worked and confirmed fill in, brighter as they get better.
        squarePaint[0].setStyle(Paint.Style.STROKE);
        squarePaint[0].setStrokeWidth(density);
        squareEdge.setColor(0x80101416);
        squareEdge.setStyle(Paint.Style.STROKE);
        squareEdge.setStrokeWidth(0);
        decodeLine = line(R.color.tracker_line_color, 1f, 0x92);
        myLine = line(R.color.tracker_in_my_line_color, 1.5f, 0xe0);
        historyLine = line(R.color.tracker_history_line_color, 1f, 0xb0);
        selectedLine = line(R.color.tracker_select_line_color, 2.5f, 0xff);
        spotText.setColor(0xffffffff);
        spotText.setTextSize(10 * context.getResources().getDisplayMetrics().scaledDensity);
        spotTextBackground.setColor(0xb5101416);
        spotEdge.setColor(0xff101416);
        spotEdge.setStyle(Paint.Style.STROKE);
        spotEdge.setStrokeWidth(density);
        this.flow = flow;
        cqColor = context.getColor(R.color.tracker_cq_dot);
        qsoColor = context.getColor(R.color.tracker_qso_dot);
        view.setOverlay(this);
        view.setOnMapTapListener(this::onTap);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | (alpha << 24);
    }

    private Paint line(int color, float widthDp, int alpha) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(withAlpha(context.getColor(color), alpha));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(widthDp * density);
        return paint;
    }

    // ---- what the tracker shows ----

    public void initMap(String grid) {
        LatLng center = MaidenheadGrid.gridToLatLng(grid);
        // The centre uses the full locator; six characters are plenty for the label.
        if (center != null) view.setCenter(center.latitude, center.longitude, grid.length() > 6 ? grid.substring(0, 6) : grid);
    }

    /** A decoded message: its grid, the path between the stations and a sender dot. */
    public synchronized void addMessage(Ft8Message msg, DatabaseOpr db) {
        String grid = msg.getMaidenheadGrid(db);
        Square square = squareFor(grid);
        if (square != null) {
            if (square.logged) square.title = square.grid;
            square.logged = false;
            square.snippet = msg.getMessageText();
            square.subDescription = String.format(java.util.Locale.US, "%d dBm , %.1f ms", msg.snr, msg.time_sec);
        }
        if (!msg.checkIsCQ()) {
            PathLine path = pathFor(msg, db);
            if (path != null) keep(path);
        }
        if (!GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom())) addStation(grid, msg);
        changed();
    }

    public synchronized void setTransmission(Ft8Message msg, DatabaseOpr db) {
        transmission = msg == null || msg.checkIsCQ() ? null : pathFor(msg, db);
        changed();
    }

    /** Ours go to {@link #myPaths}, replacing the earlier path with the same station. */
    private void keep(PathLine path) {
        String partner = partner(path.msg);
        if (partner == null) {
            decodePaths.add(path);
        } else {
            PathLine old = myPaths.remove(partner);
            if (old != null && old.selected) path.selected = true;
            myPaths.put(partner, path);
        }
    }

    /** The other station of a message that involves us, or null. */
    private static String partner(Ft8Message msg) {
        if (msg == null) return null;
        if (GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom())) {
            String to = msg.getCallsignTo();
            return to == null || to.isEmpty() ? null : to; // our CQ goes nowhere in particular
        }
        return GeneralVariables.checkIsMyCallsign(msg.getCallsignTo()) ? msg.getCallsignFrom() : null;
    }

    /** A logged QSO: the worked grid and the path from our grid. */
    public synchronized void addRecord(QSLRecordStr record) {
        Square square = squareFor(record.getGridsquare());
        if (square != null) {
            square.mode = higher(square.mode, record.isQSL || record.isLotW_QSL ? GridMode.QSL : GridMode.QSO);
            String[] texts = TrackerPopups.recordTexts(record);
            square.logged = true;
            square.title = texts[0];
            square.snippet = texts[1];
            square.subDescription = texts[2];
        }
        double[] from = latLon(record.getGridsquare()), to = latLon(record.getMy_gridsquare());
        if (from != null && to != null) recordPaths.add(new PathLine(from, to, null, record));
        changed();
    }

    /** Drops the logged contacts; their grids keep the worked or confirmed colour. */
    public synchronized void clearRecords() {
        recordPaths.clear();
        for (Square square : squares.values()) {
            if (!square.logged) continue;
            square.logged = false;
            square.title = square.grid;
            square.snippet = square.subDescription = null;
        }
        hidePopups();
        changed();
    }

    /** Raises a grid's state, preserving worked and confirmed grids. */
    public synchronized void markGrid(String grid, GridMode mode) {
        Square square = squareFor(grid);
        if (square == null) return;
        square.mode = higher(square.mode, mode);
        changed();
    }

    /** Brings a CQ station into view with its popup open. */
    public synchronized void focusCq(Ft8Message msg, DatabaseOpr db) {
        Station station = stationFor(msg);
        if (station == null) station = addStation(msg.getMaidenheadGrid(db), msg);
        if (station == null) return;
        view.showPoint(station.lat, station.lon, 6);
        hidePopups();
        openStation(station);
        changed();
    }

    /** Highlights a message's path, fits it in view and opens its popup; false without a path. */
    public synchronized boolean focusPath(Ft8Message msg, DatabaseOpr db) {
        for (PathLine p : decodePaths) p.selected = false;
        for (PathLine p : myPaths.values()) p.selected = false;
        PathLine path = pathFor(msg, db);
        if (path == null) return false;
        path.selected = true;
        keep(path);
        view.fit(Geodesy.greatCircle(path.from[0], path.from[1], path.to[0], path.to[1], 16));
        hidePopups();
        openPath(path);
        changed();
        return true;
    }

    /** Replace live activity without disturbing logged paths or an active transmission. */
    public synchronized void clearDecodes() {
        decodePaths.clear();
        myPaths.clear();
        stations.clear();
        hidePopups();
        changed();
    }

    public void hidePopups() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            popupLayer.post(this::hidePopups);
            return;
        }
        popups.clear();
        popupLayer.removeAllViews();
    }

    /** As on the classic map: all, or only new zones and unworked stations, behind their switches. */
    public synchronized void showPopups() {
        hidePopups();
        if (tipsMode == ShowTipsMode.NONE) return;
        boolean all = tipsMode == ShowTipsMode.ALL;
        if (showQSX) {
            List<PathLine> paths = shownDecodes();
            paths.addAll(myPaths.values());
            for (PathLine p : paths) {
                if (all || ((p.msg.fromDxcc || p.msg.fromItu || p.msg.fromCq)
                        && !GeneralVariables.checkQSLCallsign(p.msg.callsignFrom))) openPath(p);
            }
        }
        if (showCQ && cqDots) {
            for (Station s : stations) {
                if (!s.msg.checkIsCQ()) continue;
                if (all || ((s.msg.fromDxcc || s.msg.fromItu || s.msg.fromCq || s.msg.checkIsCQ())
                        && !GeneralVariables.checkQSLCallsign(s.msg.callsignFrom))) openStation(s);
            }
        }
    }

    /** The CQ or QSO switch: station dots and, for QSO, the paths between other stations. */
    synchronized void setDots(boolean cq, boolean visible) {
        if (cq) {
            cqDots = visible;
        } else {
            qsoDots = visible;
            if (!visible) for (PathLine p : decodePaths) p.selected = false;
        }
        hidePopups();
        changed();
    }

    /** Stations calling us stay visible with QSO off, like their paths. */
    private boolean shown(Station s) {
        return s.msg.checkIsCQ() ? cqDots : qsoDots || partner(s.msg) != null;
    }

    /** Paths between other stations; with QSO off, only one picked from the message list. */
    private List<PathLine> shownDecodes() {
        List<PathLine> shown = new ArrayList<>();
        for (PathLine p : decodePaths) if (qsoDots || p.selected) shown.add(p);
        return shown;
    }

    public void setShowCQ(boolean show) { showCQ = show; showPopups(); }
    public void setShowQSX(boolean show) { showQSX = show; showPopups(); }
    public void setShowTipsMode(ShowTipsMode mode) { tipsMode = mode; showPopups(); }
    public void refresh() { view.postInvalidate(); }

    /** Live spots to draw at their receivers; replaces the previous set. */
    public synchronized void setSpots(List<radio.yl3ask.ft8yl.spots.Spot> spots) {
        this.spots = spots;
        view.invalidate();
    }

    // ---- content ----

    private static GridMode higher(GridMode a, GridMode b) {
        return b.ordinal() > a.ordinal() ? b : a;
    }

    // Display GPS locators at the same precision as tap lookup and the map label.
    static String squareKey(String grid) {
        String key = MaidenheadGrid.canonicalGrid(grid);
        return key != null && key.length() > 6 ? key.substring(0, 6) : key;
    }

    private Square squareFor(String grid) {
        grid = squareKey(grid);
        if (grid == null) return null;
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
        if (at == null && msg.fromLatLng != null) at = new double[]{msg.fromLatLng.latitude, msg.fromLatLng.longitude};
        if (at == null) at = country(msg.getCallsignFrom());
        if (at == null) return null;
        Station station = new Station(msg, at[0], at[1]);
        stations.add(station);
        return station;
    }

    private PathLine pathFor(Ft8Message msg, DatabaseOpr db) {
        // Our own end is our locator: our call is rarely in the callsign database.
        double[] mine = latLon(preferences().myMaidenheadGrid);
        double[] from = GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom()) ? mine : latLon(msg.getMaidenheadGrid(db));
        double[] to = GeneralVariables.checkIsMyCallsign(msg.getCallsignTo()) ? mine : latLon(msg.getToMaidenheadGrid(db));
        if (from == null && msg.fromLatLng != null) from = new double[]{msg.fromLatLng.latitude, msg.fromLatLng.longitude};
        if (to == null && msg.toLatLng != null) to = new double[]{msg.toLatLng.latitude, msg.toLatLng.longitude};
        if (from == null) from = country(msg.getCallsignFrom());
        if (to == null) to = country(msg.getCallsignTo());
        return from == null || to == null ? null : new PathLine(from, to, msg, null);
    }

    /** Where a callsign's country is, when its locator is unknown; null if not found. */
    private static double[] country(String callsign) {
        if (callsign == null || callsign.isEmpty() || callsign.contains("...")
                || GeneralVariables.callsignDatabase == null) return null;
        radio.yl3ask.ft8yl.callsign.CallsignInfo info =
                GeneralVariables.callsignDatabase.getCallInfo(callsign.replace("<", "").replace(">", ""));
        return info == null ? null : new double[]{info.Latitude, -info.Longitude}; // cty.dat counts west positive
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

    // ---- popups ----

    /** A tap opens the popup of the CQ station, path or grid square under it, or closes all. */
    private synchronized void onTap(double lat, double lon, float x, float y) {
        MapFrame frame = view.getFrame();
        if (frame == null) return;
        hidePopups();
        float[] at = new float[2], prev = new float[2];
        float reach = 14 * density;
        Station nearest = null;
        double best = reach;
        for (Station s : stations) {
            if (!shown(s)) continue;
            frame.toScreen(s.lat, s.lon, at);
            double distance = Math.hypot(x - at[0], y - at[1]);
            if (distance <= best) {
                best = distance;
                nearest = s;
            }
        }
        if (nearest != null) {
            openStation(nearest);
            return;
        }
        List<PathLine> paths = shownDecodes();
        paths.addAll(myPaths.values());
        if (transmission != null) paths.add(transmission);
        paths.addAll(recordPaths);
        for (PathLine p : paths) {
            double[][] points = pathPoints(p);
            for (int i = 0; i < points.length; i++) {
                frame.toScreen(points[i][0], points[i][1], at);
                // Skip exactly the gaps left by addPath at the projection rim.
                if (i > 0 && Math.hypot(at[0] - prev[0], at[1] - prev[1]) <= WRAP_KM * frame.pxPerKm
                        && segmentDistance(x, y, prev, at) < reach) {
                    openPath(p);
                    return;
                }
                prev[0] = at[0];
                prev[1] = at[1];
            }
        }
        String tapped = MaidenheadGrid.getGridSquare(new LatLng(lat, lon));
        for (int length : new int[]{6, 4, 2}) {
            Square square = tapped.length() >= length ? squares.get(tapped.substring(0, length)) : null;
            if (square != null && square.drawn) {
                double[] c = latLon(square.grid);
                View v = inflate(R.layout.tracker_record_info_win);
                TrackerPopups.setRecordTexts(v, square.title, square.snippet, square.subDescription);
                pin(v, c[0], c[1], 0);
                return;
            }
        }
    }

    private static float segmentDistance(float x, float y, float[] a, float[] b) {
        float dx = b[0] - a[0], dy = b[1] - a[1];
        float t = dx == 0 && dy == 0 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / (dx * dx + dy * dy)));
        return (float) Math.hypot(x - (a[0] + t * dx), y - (a[1] + t * dy));
    }

    private void openStation(Station s) {
        View v = inflate(R.layout.tracker_cq_marker_info_win);
        TrackerPopups.styleCq(v, s.msg, mainViewModel);
        String grid = MaidenheadGrid.getGridSquare(new LatLng(s.lat, s.lon));
        TrackerPopups.setCqTexts(v, s.msg.getMessageText(),
                String.format(java.util.Locale.US, "%d dBm , %.1f ms", s.msg.snr, s.msg.time_sec),
                String.format("%s , %s", MaidenheadGrid.getDistStr(grid, preferences().myMaidenheadGrid),
                        s.msg.fromWhere));
        pin(v, s.lat, s.lon, 6 * density);
    }

    private void openPath(PathLine p) {
        double[] middle = Geodesy.greatCircle(p.from[0], p.from[1], p.to[0], p.to[1], 2)[1];
        View v;
        if (p.record != null) {
            v = inflate(R.layout.tracker_record_info_win);
            String[] texts = TrackerPopups.recordTexts(p.record);
            TrackerPopups.setRecordTexts(v, texts[0], texts[1], texts[2]);
        } else {
            v = inflate(R.layout.tracker_grid_info_win);
            TrackerPopups.stylePath(v, p.msg);
            TrackerPopups.setPathTexts(v, p.msg.getMessageText(), String.format("%s<--%s", p.msg.toWhere, p.msg.fromWhere),
                    String.format(java.util.Locale.US, "%dBm , %.1f ms , %s", p.msg.snr, p.msg.time_sec,
                            MaidenheadGrid.getDistLatLngStr(new LatLng(p.from[0], p.from[1]), new LatLng(p.to[0], p.to[1]))));
        }
        pin(v, middle[0], middle[1], 0);
    }

    private View inflate(int layout) {
        return LayoutInflater.from(context).inflate(layout, popupLayer, false);
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void pin(View v, double lat, double lon, float lift) {
        Popup popup = new Popup(v, lat, lon, lift);
        v.setOnTouchListener((touched, e) -> { // a tap on the popup closes it; its buttons still work
            if (e.getAction() == MotionEvent.ACTION_UP) {
                popups.remove(popup);
                popupLayer.removeView(touched);
            }
            return true;
        });
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popups.add(popup);
        popupLayer.addView(v);
        place(popup, view.getFrame());
    }

    private void place(Popup p, MapFrame frame) {
        if (frame == null) return;
        float[] at = new float[2];
        frame.toScreen(p.lat, p.lon, at);
        p.view.setTranslationX(at[0] - p.view.getMeasuredWidth() / 2f);
        p.view.setTranslationY(at[1] - p.lift - p.view.getMeasuredHeight() - 4 * density);
    }

    // ---- drawing ----

    @Override
    public void drawAreas(Canvas canvas, MapFrame frame) {
        synchronized (this) {
            if (dirty || builtFor != frame.projection) rebuild(frame.projection);
        }
        for (int i = 0; i < 3; i++) drawKm(canvas, frame, squarePaths[i], squarePaint[i]);
        drawKm(canvas, frame, squareEdges, squareEdge);
    }

    @Override
    public void draw(Canvas canvas, MapFrame frame) {
        List<Station> visible;
        synchronized (this) {
            if (dirty || builtFor != frame.projection) rebuild(frame.projection);
            visible = new ArrayList<>(stations);
        }
        drawKm(canvas, frame, historyLines, historyLine);
        flow.present(frame);
        drawKm(canvas, frame, decodeLines, decodeLine);
        drawKm(canvas, frame, myLines, myLine);
        drawKm(canvas, frame, selectedLines, selectedLine);
        drawSpots(canvas, frame);
        float[] at = new float[2];
        for (Station s : visible) {
            if (!shown(s)) continue;
            frame.toScreen(s.lat, s.lon, at);
            marker.setColor(0xff101416);
            canvas.drawCircle(at[0], at[1], 5 * density, marker);
            marker.setColor(s.msg.checkIsCQ() ? cqColor : qsoColor);
            canvas.drawCircle(at[0], at[1], 3.8f * density, marker);
        }
        for (Popup p : popups) place(p, frame); // keep popups on their points as the map moves
    }

    /** Receivers of our signal in cyan, of signals from around us in grey, fading over 15 minutes. */
    private void drawSpots(Canvas canvas, MapFrame frame) {
        List<radio.yl3ask.ft8yl.spots.Spot> current;
        synchronized (this) { current = spots; }
        if (current.isEmpty()) return;
        long now = System.currentTimeMillis() / 1000;
        String me = preferences().myCallsign == null ? "" : preferences().myCallsign.trim();
        float[] at = new float[2];
        for (radio.yl3ask.ft8yl.spots.Spot s : current) {
            double[] where = receiver(s);
            if (where == null) continue;
            boolean ours = s.sender.equalsIgnoreCase(me);
            float fade = Math.max(0.25f, 1 - (now - s.time) / (float) SPOT_FADE_S);
            spotPaint.setColor(ours ? 0xff22d3ee : 0xffd1d5db);
            spotPaint.setAlpha(Math.round(255 * fade));
            frame.toScreen(where[0], where[1], at);
            float radius = (ours ? 3.5f : 2.5f) * density;
            canvas.drawCircle(at[0], at[1], radius, spotPaint);
            // Around the dot, not under it: a faded dot would darken. Sets it off from the grid squares.
            spotEdge.setAlpha(spotPaint.getAlpha());
            canvas.drawCircle(at[0], at[1], radius + density / 2, spotEdge);
        }
        if (frame.pxPerKm < SPOT_LABEL_DP_PER_KM * density) return;
        if (labelledSpots != current || labelledFor != frame.projection || labelledScale != frame.pxPerKm) {
            spotLabels.clear();
            placeLabels(frame, current, me, true);
            placeLabels(frame, current, me, false);
            labelledSpots = current;
            labelledFor = frame.projection;
            labelledScale = frame.pxPerKm;
        }
        canvas.save();
        canvas.translate(frame.centerX, frame.centerY);
        for (SpotLabel label : spotLabels) {
            RectF box = label.box;
            if (box.right < -frame.centerX || box.left > view.getWidth() - frame.centerX
                    || box.bottom < -frame.centerY || box.top > view.getHeight() - frame.centerY) continue;
            canvas.drawRoundRect(box, 3 * density, 3 * density, spotTextBackground);
            canvas.drawText(label.text, box.left + 3 * density, box.centerY() + spotText.getTextSize() * 0.36f, spotText);
        }
        canvas.restore();
    }

    /**
     * Reported strength beside each spot, newest first, skipping labels that would overlap. Places
     * them relative to the map centre and on or off screen alike, so panning never changes the choice.
     */
    private void placeLabels(MapFrame frame, List<radio.yl3ask.ft8yl.spots.Spot> current, String me, boolean ours) {
        float[] at = new float[2];
        float height = spotText.getTextSize() + 2 * density;
        for (int i = current.size() - 1; i >= 0; i--) {
            radio.yl3ask.ft8yl.spots.Spot s = current.get(i);
            if (s.snr == radio.yl3ask.ft8yl.spots.Spot.NO_SNR || s.sender.equalsIgnoreCase(me) != ours) continue;
            double[] where = receiver(s);
            if (where == null) continue;
            frame.toScreen(where[0], where[1], at);
            String text = s.snr > 0 ? "+" + s.snr : Integer.toString(s.snr);
            float left = at[0] - frame.centerX + 6 * density, y = at[1] - frame.centerY;
            RectF box = new RectF(left, y - height / 2, left + spotText.measureText(text) + 6 * density, y + height / 2);
            boolean free = true;
            for (SpotLabel other : spotLabels) if (RectF.intersects(box, other.box)) { free = false; break; }
            if (free) spotLabels.add(new SpotLabel(box, text));
        }
    }

    private double[] receiver(radio.yl3ask.ft8yl.spots.Spot s) {
        double[] where = locators.get(s.receiverLocator);
        if (where == null && !locators.containsKey(s.receiverLocator)) {
            where = latLon(s.receiverLocator.substring(0, s.receiverLocator.length() >= 6 ? 6 : 4));
            locators.put(s.receiverLocator, where);
        }
        return where;
    }

    /** Km paths are moved to the screen, so dashes and widths stay in pixels at any zoom. */
    private void drawKm(Canvas canvas, MapFrame frame, Path km, Paint paint) {
        if (km.isEmpty()) return;
        km.transform(frame.kmToScreen, screen);
        canvas.drawPath(screen, paint);
    }

    static void projectSquare(AzimuthalProjection projection, String grid, Path target) {
        target.rewind();
        LatLng[] corners = MaidenheadGrid.gridToPolygon(grid);
        if (corners == null) return;
        double[] km = new double[2];
        double firstX = 0, firstY = 0;
        for (int c = 0; c < corners.length; c++) {
            LatLng a = corners[c], b = corners[(c + 1) % corners.length];
            // LatLng wraps +180 to -180. Interpolate the short arc in either direction.
            double deltaLon = Math.IEEEremainder(b.longitude - a.longitude, 360);
            for (int s = 0; s < 4; s++) { // a square's edges are parallels and meridians, not great circles
                double t = s / 4.0;
                double prevX = km[0], prevY = km[1];
                projection.forward(a.latitude + (b.latitude - a.latitude) * t,
                        a.longitude + deltaLon * t, km);
                if (c == 0 && s == 0) {
                    firstX = km[0];
                    firstY = km[1];
                    target.moveTo((float) firstX, (float) firstY);
                } else if (Math.hypot(km[0] - prevX, km[1] - prevY) > WRAP_KM) {
                    // A closed fill across the antipode would cut across the entire disc.
                    target.rewind();
                    return;
                } else {
                    target.lineTo((float) km[0], (float) km[1]);
                }
            }
        }
        if (Math.hypot(km[0] - firstX, km[1] - firstY) > WRAP_KM) target.rewind();
        else target.close();
    }

    private void rebuild(AzimuthalProjection projection) {
        for (Path p : squarePaths) p.rewind();
        squareEdges.rewind();
        Path boundary = new Path();
        for (Square square : squares.values()) {
            projectSquare(projection, square.grid, boundary);
            square.drawn = !boundary.isEmpty();
            if (!square.drawn) continue;
            squarePaths[square.mode.ordinal()].addPath(boundary);
            // Six-character squares are too small for an edge: it would hide the fill.
            if (square.mode != GridMode.QSX && square.grid.length() <= 4) squareEdges.addPath(boundary);
        }
        flow.reset();
        directions.clear();
        for (PathLine p : decodePaths) rememberDirection(p.msg);
        for (PathLine p : myPaths.values()) rememberDirection(p.msg);
        if (transmission != null) rememberDirection(transmission.msg);
        decodeLines.rewind();
        myLines.rewind();
        historyLines.rewind();
        selectedLines.rewind();
        for (PathLine p : recordPaths) addPath(projection, p, p.selected ? selectedLines : historyLines);
        for (PathLine p : shownDecodes()) addPath(projection, p, p.selected ? selectedLines : decodeLines);
        for (PathLine p : myPaths.values()) addPath(projection, p, p.selected ? selectedLines : myLines);
        if (transmission != null) addPath(projection, transmission, myLines);
        builtFor = projection;
        dirty = false;
    }

    private void rememberDirection(Ft8Message msg) {
        directions.add(msg.getCallsignFrom() + ">" + msg.getCallsignTo());
    }

    // Only the animation is inferred. Never create a decoded row, station or log entry.
    private boolean inferReply(Ft8Message msg) {
        if (msg.isTransmitRow || msg.extraInfo == null || (msg.i3 != 1 && msg.i3 != 2 && msg.i3 != 4)) return false;
        String from = msg.getCallsignFrom(), to = msg.getCallsignTo();
        if (from.isEmpty() || to.isEmpty() || from.equals(to) || from.contains("...") || to.contains("...")) return false;
        if (!GeneralVariables.checkFun4_5(msg.extraInfo) && !msg.extraInfo.trim().matches("R[+-][0-9]{2}")) return false;
        return directions.add(to + ">" + from);
    }

    private static double[][] pathPoints(PathLine line) {
        double degrees = Math.toDegrees(Geodesy.distanceKm(line.from[0], line.from[1], line.to[0], line.to[1])
                / AzimuthalProjection.EARTH_RADIUS_KM);
        return Geodesy.greatCircle(line.from[0], line.from[1], line.to[0], line.to[1],
                Math.max(2, (int) Math.ceil(degrees / 2)));
    }

    private void addPath(AzimuthalProjection projection, PathLine line, Path target) {
        double[][] points = pathPoints(line);
        double[] km = new double[2];
        float[] route = line.msg == null ? null : new float[points.length * 2];
        double prevX = 0, prevY = 0;
        for (int i = 0; i < points.length; i++) {
            projection.forward(points[i][0], points[i][1], km);
            if (route != null) {
                route[2 * i] = (float) km[0];
                route[2 * i + 1] = (float) km[1];
            }
            if (i == 0 || Math.hypot(km[0] - prevX, km[1] - prevY) > WRAP_KM) target.moveTo((float) km[0], (float) km[1]);
            else target.lineTo((float) km[0], (float) km[1]);
            prevX = km[0];
            prevY = km[1];
        }
        if (route != null) flow.add(route, partner(line.msg) != null, line != transmission && inferReply(line.msg));
    }
}
