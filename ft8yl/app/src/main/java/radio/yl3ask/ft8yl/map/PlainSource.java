package radio.yl3ask.ft8yl.map;

import android.graphics.Canvas;
import android.graphics.Paint;

/** No geography: the sea disc only, for a clean heading chart. */
public final class PlainSource implements MapSource {
    public static final String ID = "plain";
    private final Paint sea = new Paint(Paint.ANTI_ALIAS_FLAG);

    public PlainSource() {
        sea.setColor(MapColors.SEA);
    }

    @Override public String id() { return ID; }

    @Override public void draw(Canvas canvas, MapFrame frame) {
        canvas.drawCircle(frame.centerX, frame.centerY, frame.rimPx(), sea);
    }
}
