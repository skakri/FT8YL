package radio.yl3ask.ft8yl.grid_tracker;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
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
import radio.yl3ask.ft8yl.ui.ToastMessage;

/**
 * The grid tracker's map, azimuthal and centred on our grid: worked and heard grid squares, paths between stations
 * (straight from our grid, curved between others) and CQ markers, with the tracker's popups:
 * tapped, or opened by the tips mode, pinned to their point as the map moves.
 */
final class TrackerMap implements MapOverlay {
    /** A grid's state only ever rises: heard (QSX), worked (QSO), confirmed (QSL). */
    enum GridMode { QSX, QSO, QSL }

    /** Which popups open by themselves: all, only for new zones and unworked stations, or none. */
    enum ShowTipsMode { ALL, NEW, NONE }

    /** Dashed paths: dash and gap lengths, how fast they flow, and how often the map redraws for it. */
    private static final float DASH_DP = 5, GAP_DP = 4, DASH_SPEED_DP_S = 18;
    private static final long ANIMATION_FRAME_MS = 66;

    /** Opacity of grid square fills, 0-255. */
    private static final int SQUARE_ALPHA = 0x48;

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
        long seenMillis = System.currentTimeMillis();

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
    /**
     * Paths of our own QSOs: what we sent and what was sent to us, one per station. They outlive
     * a slot, so a QSO stays drawn while it runs and for {@link #MY_PATH_KEEP_MS} after.
     */
    private final Map<String, PathLine> myPaths = new LinkedHashMap<>();
    private static final long MY_PATH_KEEP_MS = 5 * 60_000L;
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
    // PSK Reporter spots: where we, or senders around us, are heard; positions cached by locator.
    private static final long SPOT_FADE_S = 15 * 60;
    private List<radio.yl3ask.ft8yl.spots.Spot> spots = new ArrayList<>();
    private final Map<String, double[]> locators = new java.util.HashMap<>();
    private final Paint spotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    TrackerMap(Context context, AzimuthalMapView view, FrameLayout popupLayer, MainViewModel mainViewModel) {
        this.context = context;
        this.view = view;
        this.popupLayer = popupLayer;
        this.mainViewModel = mainViewModel;
        density = context.getResources().getDisplayMetrics().density;
        int[] fills = {R.color.tracker_sample_qsx_color, R.color.tracker_sample_qso_color, R.color.tracker_sample_qsl_color};
        for (int i = 0; i < 3; i++) {
            squareFill[i] = new Paint(Paint.ANTI_ALIAS_FLAG);
            // The colour key's hues, faint enough for the map underneath to show through.
            squareFill[i].setColor(withAlpha(context.getColor(fills[i]), SQUARE_ALPHA));
        }
        squareEdge.setColor(0x26ffffff);
        squareEdge.setStyle(Paint.Style.STROKE);
        squareEdge.setStrokeWidth(0);
        decodeLine = line(R.color.tracker_line_color, 1f, true, 0xa0);
        myLine = line(R.color.tracker_in_my_line_color, 1.5f, true, 0xe0);
        historyLine = line(R.color.tracker_history_line_color, 1f, false, 0xb0);
        selectedLine = line(R.color.tracker_select_line_color, 2.5f, false, 0xff);
        megaphone = icon(0);
        megaphoneWorked = icon(context.getColor(R.color.tracker_cq_marker_is_qso_color));
        megaphoneWorkedElsewhere = icon(context.getColor(R.color.tracker_cq_marker_other_is_qso_color));
        view.setOverlay(this);
        view.setOnMapTapListener(this::onTap);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | (alpha << 24);
    }

    private Paint line(int color, float widthDp, boolean dashed, int alpha) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(withAlpha(context.getColor(color), alpha));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(widthDp * density);
        if (dashed) paint.setPathEffect(new DashPathEffect(new float[]{DASH_DP * density, GAP_DP * density}, 0));
        return paint;
    }

    private Drawable icon(int tint) {
        Drawable d = context.getDrawable(R.drawable.lucide_megaphone).mutate();
        if (tint != 0) d.setColorFilter(tint, PorterDuff.Mode.SRC_ATOP);
        return d;
    }

    // ---- what the tracker shows ----

    public void initMap(String grid) {
        LatLng center = MaidenheadGrid.gridToLatLng(grid);
        // The centre uses the full locator; six characters are plenty for the label.
        if (center != null) view.setCenter(center.latitude, center.longitude, grid.length() > 6 ? grid.substring(0, 6) : grid);
    }

    /** A decoded message: its grid, the path between the stations and, for a CQ, a marker. */
    public synchronized void addMessage(Ft8Message msg, DatabaseOpr db) {
        String grid = msg.getMaidenheadGrid(db);
        Square square = squareFor(grid);
        if (square != null) {
            square.snippet = msg.getMessageText();
            square.subDescription = String.format(java.util.Locale.US, "%d dBm , %.1f ms", msg.snr, msg.time_sec);
        }
        PathLine path = pathFor(msg, db);
        if (path != null) keep(path);
        if (msg.checkIsCQ()) addStation(grid, msg);
        changed();
    }

    /** Our own transmission: a path from our grid to the station called. */
    public synchronized void addTransmission(Ft8Message msg, DatabaseOpr db) {
        PathLine path = pathFor(msg, db);
        if (path != null) {
            keep(path);
            changed();
        }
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
            square.title = texts[0];
            square.snippet = texts[1];
            square.subDescription = texts[2];
        }
        double[] from = latLon(record.getGridsquare()), to = latLon(record.getMy_gridsquare());
        if (from != null && to != null) recordPaths.add(new PathLine(from, to, null, record));
        changed();
    }

    /** Raises a grid's state; returns false if the grid was not on the map yet. */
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

    /** Removes the previous slot's paths and CQ markers when a new decode starts. */
    public synchronized void clearDecodes() {
        decodePaths.clear();
        long oldest = System.currentTimeMillis() - MY_PATH_KEEP_MS;
        myPaths.values().removeIf(p -> p.seenMillis < oldest);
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
            List<PathLine> paths = new ArrayList<>(decodePaths);
            paths.addAll(myPaths.values());
            for (PathLine p : paths) {
                if (all || ((p.msg.fromDxcc || p.msg.fromItu || p.msg.fromCq)
                        && !GeneralVariables.checkQSLCallsign(p.msg.callsignFrom))) openPath(p);
            }
        }
        if (showCQ) {
            for (Station s : stations) {
                if (all || ((s.msg.fromDxcc || s.msg.fromItu || s.msg.fromCq || s.msg.checkIsCQ())
                        && !GeneralVariables.checkQSLCallsign(s.msg.callsignFrom))) openStation(s);
            }
        }
    }

    public void setShowCQ(boolean show) { showCQ = show; showPopups(); view.invalidate(); }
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
        if (msg.fromCq || msg.fromItu || msg.fromDxcc) {
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                    R.string.tracker_new_zone_found), msg.getMessageText()));
        }
        Station station = new Station(msg, at[0], at[1]);
        stations.add(station);
        return station;
    }

    private PathLine pathFor(Ft8Message msg, DatabaseOpr db) {
        // Our own end is our locator: our call is rarely in the callsign database.
        double[] mine = latLon(GeneralVariables.getMyMaidenheadGrid());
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
        if (showCQ) {
            for (Station s : stations) {
                frame.toScreen(s.lat, s.lon, at);
                if (Math.abs(x - at[0]) < reach && y > at[1] - 24 * density - reach / 2 && y < at[1] + reach / 2) {
                    openStation(s);
                    return;
                }
            }
        }
        List<PathLine> paths = new ArrayList<>(decodePaths);
        paths.addAll(myPaths.values());
        paths.addAll(recordPaths);
        for (PathLine p : paths) {
            double[][] points = Geodesy.greatCircle(p.from[0], p.from[1], p.to[0], p.to[1], 32);
            for (int i = 0; i < points.length; i++) {
                frame.toScreen(points[i][0], points[i][1], at);
                // A step longer than the map's radius wraps around the rim: not a drawn segment.
                if (i > 0 && Math.hypot(at[0] - prev[0], at[1] - prev[1]) < frame.rimPx()
                        && segmentDistance(x, y, prev, at) < reach) {
                    openPath(p);
                    return;
                }
                prev[0] = at[0];
                prev[1] = at[1];
            }
        }
        String tapped = MaidenheadGrid.getGridSquare(new LatLng(lat, lon));
        for (int length : new int[]{6, 4}) {
            Square square = tapped.length() >= length ? squares.get(tapped.substring(0, length)) : null;
            if (square != null) {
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
                String.format("%s , %s", MaidenheadGrid.getDistStr(grid, GeneralVariables.getMyMaidenheadGrid()),
                        s.msg.fromWhere));
        pin(v, s.lat, s.lon, 24 * density);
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
    public void draw(Canvas canvas, MapFrame frame) {
        List<Station> visible;
        synchronized (this) {
            if (dirty || builtFor != frame.projection) rebuild(frame.projection);
            visible = showCQ ? new ArrayList<>(stations) : new ArrayList<>();
        }
        for (int i = 0; i < 3; i++) drawKm(canvas, frame, squareFills[i], squareFill[i]);
        drawKm(canvas, frame, squareEdges, squareEdge);
        drawKm(canvas, frame, historyLines, historyLine);
        if (!decodeLines.isEmpty() || !myLines.isEmpty()) {
            // Dashes run from the sender to the station called, as on the classic map.
            float cycle = DASH_DP * density + GAP_DP * density;
            float moved = (android.os.SystemClock.uptimeMillis() * DASH_SPEED_DP_S * density / 1000f) % cycle;
            DashPathEffect dashes = new DashPathEffect(new float[]{DASH_DP * density, GAP_DP * density}, cycle - moved);
            decodeLine.setPathEffect(dashes);
            myLine.setPathEffect(dashes);
            view.postInvalidateDelayed(ANIMATION_FRAME_MS); // only while dashed paths are drawn
        }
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
        drawSpots(canvas, frame);
        for (Popup p : popups) place(p, frame); // keep popups on their points as the map moves
    }

    /** Receivers of our signal in cyan, of signals from around us in grey, fading over 15 minutes. */
    private void drawSpots(Canvas canvas, MapFrame frame) {
        List<radio.yl3ask.ft8yl.spots.Spot> current;
        synchronized (this) { current = spots; }
        if (current.isEmpty()) return;
        long now = System.currentTimeMillis() / 1000;
        String me = GeneralVariables.myCallsign == null ? "" : GeneralVariables.myCallsign.trim();
        float[] at = new float[2];
        for (radio.yl3ask.ft8yl.spots.Spot s : current) {
            double[] where = locators.get(s.receiverLocator);
            if (where == null && !locators.containsKey(s.receiverLocator)) {
                String loc = s.receiverLocator.length() >= 6 ? s.receiverLocator.substring(0, 6) : s.receiverLocator.substring(0, 4);
                where = latLon(loc);
                locators.put(s.receiverLocator, where);
            }
            if (where == null) continue;
            boolean ours = s.sender.equalsIgnoreCase(me);
            float fade = Math.max(0.25f, 1 - (now - s.time) / (float) SPOT_FADE_S);
            spotPaint.setColor(ours ? 0xff22d3ee : 0xffd1d5db);
            spotPaint.setAlpha(Math.round(255 * fade));
            frame.toScreen(where[0], where[1], at);
            canvas.drawCircle(at[0], at[1], (ours ? 3.5f : 2.5f) * density, spotPaint);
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
        for (PathLine p : decodePaths) addPath(projection, p, p.selected ? selectedLines : decodeLines);
        for (PathLine p : myPaths.values()) addPath(projection, p, p.selected ? selectedLines : myLines);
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
