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
    private final Paint sea = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint land = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coast = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    // In map km, built once per centre; drawing only scales them.
    private AzimuthalProjection builtFor;
    private Path landPath;
    private Path wrappedLandPath; // rings around the antipode: their land lies between them and the rim
    private Path borderPath;

    public OutlineSource(Context context) {
        this.context = context.getApplicationContext();
        sea.setColor(MapColors.SEA);
        land.setColor(MapColors.LAND);
        coast.setColor(MapColors.COAST);
        coast.setStyle(Paint.Style.STROKE);
        coast.setStrokeWidth(0); // hairline: one pixel at any zoom
        border.setColor(MapColors.BORDER);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(0);
    }

    @Override public String id() { return ID; }

    @Override public void draw(Canvas canvas, MapFrame frame) {
        canvas.drawCircle(frame.centerX, frame.centerY, frame.rimPx(), sea);
        if (!build(frame.projection)) return;
        canvas.save();
        canvas.concat(frame.kmToScreen);
        canvas.drawPath(wrappedLandPath, land);
        canvas.drawPath(landPath, land);
        canvas.drawPath(landPath, coast);
        canvas.drawPath(borderPath, border);
        canvas.restore();
    }

    private boolean build(AzimuthalProjection projection) {
        if (projection == builtFor) return true;
        Outlines data = load(context);
        if (data == null) return false;
        double antipodeLat = -projection.centerLat();
        double antipodeLon = AzimuthalProjection.normalizeLon(projection.centerLon() + 180);
        landPath = new Path();
        wrappedLandPath = new Path();
        wrappedLandPath.setFillType(Path.FillType.EVEN_ODD);
        for (short[] ring : data.layers.get(Outlines.LAND)) {
            boolean wraps = Outlines.encloses(ring, antipodeLat, antipodeLon);
            for (float[] run : Outlines.project(ring, true, projection)) {
                addRun(wraps ? wrappedLandPath : landPath, run, true);
            }
            if (wraps) wrappedLandPath.addCircle(0, 0, (float) AzimuthalProjection.RIM_KM, Path.Direction.CW);
        }
        borderPath = new Path();
        if (data.layers.size() > Outlines.BORDERS) {
            for (short[] line : data.layers.get(Outlines.BORDERS)) {
                for (float[] run : Outlines.project(line, false, projection)) addRun(borderPath, run, false);
            }
        }
        builtFor = projection;
        return true;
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
