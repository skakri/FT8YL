package radio.yl3ask.ft8yl.map;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Natural Earth land, coastlines and country borders (public domain), as crisp lines. */
public final class OutlineSource implements MapSource {
    public static final String ID = "outlines";
    private static Outlines outlines;

    private final Context context;
    private final float density;
    private final Paint sea = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint land = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coast = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    // In map km, built once per centre; drawing only scales them.
    private static final class Geometry {
        final AzimuthalProjection projection;
        final Path land = new Path(), wrapped = new Path(), borders = new Path();

        Geometry(AzimuthalProjection projection) {
            this.projection = projection;
        }
    }

    // Kept when the map closes, so that it reopens with its coastlines.
    private static volatile Geometry geometry;

    public OutlineSource(Context context) {
        this.context = context.getApplicationContext();
        sea.setColor(MapColors.SEA);
        land.setColor(MapColors.LAND);
        coast.setColor(MapColors.COAST);
        coast.setStyle(Paint.Style.STROKE);
        density = context.getResources().getDisplayMetrics().density;
        border.setColor(MapColors.BORDER);
        border.setStyle(Paint.Style.STROKE);
    }

    @Override public String id() { return ID; }

    @Override public void draw(Canvas canvas, MapFrame frame) {
        canvas.drawCircle(frame.centerX, frame.centerY, frame.rimPx(), sea);
        Geometry ready = geometry;
        if (ready == null || ready.projection != frame.projection) return;
        canvas.save();
        canvas.concat(frame.kmToScreen);
        canvas.drawPath(ready.wrapped, land);
        canvas.drawPath(ready.land, land);
        canvas.restore();
    }

    @Override public void drawLines(Canvas canvas, MapFrame frame) {
        Geometry ready = geometry;
        if (ready == null || ready.projection != frame.projection) return;
        coast.setStrokeWidth(density / frame.pxPerKm); // the paths are in km
        border.setStrokeWidth(0.7f * density / frame.pxPerKm);
        canvas.save();
        canvas.concat(frame.kmToScreen);
        canvas.drawPath(ready.land, coast);
        canvas.drawPath(ready.borders, border);
        canvas.restore();
    }

    // Publish all paths together. Once visible to Canvas they are never mutated.
    void prepare(AzimuthalProjection projection) {
        Geometry ready = geometry;
        if (ready != null && ready.projection == projection) return;
        Outlines data = load(context);
        if (data == null) return;
        double antipodeLat = -projection.centerLat();
        double antipodeLon = AzimuthalProjection.normalizeLon(projection.centerLon() + 180);
        Geometry next = new Geometry(projection);
        next.wrapped.setFillType(Path.FillType.EVEN_ODD);
        for (short[] ring : data.layers.get(Outlines.LAND)) {
            if (Thread.currentThread().isInterrupted()) return;
            boolean wraps = Outlines.encloses(ring, antipodeLat, antipodeLon);
            for (float[] run : Outlines.project(ring, true, projection)) {
                addRun(wraps ? next.wrapped : next.land, run, true);
            }
            if (wraps) next.wrapped.addCircle(0, 0, (float) AzimuthalProjection.RIM_KM, Path.Direction.CW);
        }
        if (data.layers.size() > Outlines.BORDERS) {
            for (short[] line : data.layers.get(Outlines.BORDERS)) {
                for (float[] run : Outlines.project(line, false, projection)) addRun(next.borders, run, false);
            }
        }
        if (!Thread.currentThread().isInterrupted()) geometry = next;
    }

    private static void addRun(Path path, float[] run, boolean close) {
        path.moveTo(run[0], run[1]);
        for (int i = 2; i < run.length; i += 2) path.lineTo(run[i], run[i + 1]);
        if (close) path.close();
    }

    private static synchronized Outlines load(Context context) {
        if (outlines == null) {
            try (InputStream in = context.getAssets().open("map_outlines.bin")) {
                outlines = Outlines.read(in);
            } catch (IOException e) {
                android.util.Log.e("OutlineSource", "Could not read map outlines", e);
            }
        }
        return outlines;
    }
}
