package radio.yl3ask.ft8yl.grid_tracker;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import radio.yl3ask.ft8yl.map.MapFrame;

/** A separate display list so moving pulses don't invalidate the basemap, shading or static paths. */
public final class PathFlowView extends View {
    private static final long CYCLE_MS = 2400;
    private static final class Batch {
        final List<float[]> routes = new ArrayList<>();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float[] points = new float[0];

        Batch(int color, float diameter) {
            paint.setColor(color);
            paint.setStrokeWidth(diameter);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void draw(Canvas canvas, MapFrame frame, float phase) {
            int required = routes.size() * 2;
            if (points.length < required) points = new float[required];
            int count = 0;
            for (int i = 0; i < routes.size(); i++) {
                float[] xy = routes.get(i);
                float index = phase * (xy.length / 2 - 1);
                int j = Math.min((int) index * 2, xy.length - 4);
                float fraction = index - j / 2;
                float dx = xy[j + 2] - xy[j], dy = xy[j + 3] - xy[j + 1];
                if (dx * dx + dy * dy > TrackerMap.WRAP_KM * TrackerMap.WRAP_KM) continue;
                points[count++] = frame.centerX + (xy[j] + dx * fraction) * frame.pxPerKm;
                points[count++] = frame.centerY - (xy[j + 1] + dy * fraction) * frame.pxPerKm;
            }
            if (count > 0) canvas.drawPoints(points, 0, count, paint);
        }
    }

    private final Batch other, mine, inferred;
    private boolean showInferred = true;
    private MapFrame frame;

    public PathFlowView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float dp = getResources().getDisplayMetrics().density;
        inferred = new Batch(0x88ffffff, 3 * dp);
        other = new Batch(0xffffffff, 3 * dp);
        mine = new Batch(0xffffd9a8, 5 * dp);
    }

    void setShowInferred(boolean show) {
        showInferred = show;
        invalidate();
    }

    void reset() {
        inferred.routes.clear();
        other.routes.clear();
        mine.routes.clear();
        invalidate();
    }

    void add(float[] xy, boolean personal, boolean inferReply) {
        if (inferReply) inferred.routes.add(xy);
        (personal ? mine : other).routes.add(xy);
    }

    void present(MapFrame next) {
        frame = next;
        if (!other.routes.isEmpty() || !mine.routes.isEmpty()) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (frame == null || (other.routes.isEmpty() && mine.routes.isEmpty())) return;
        float phase = (getDrawingTime() % CYCLE_MS) / (float) CYCLE_MS;
        if (showInferred) inferred.draw(canvas, frame, 1f - phase);
        other.draw(canvas, frame, phase);
        mine.draw(canvas, frame, phase);
        postInvalidateOnAnimation();
    }
}
