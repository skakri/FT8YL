package radio.yl3ask.ft8yl.map;

import android.graphics.Canvas;

/** Content drawn over the base map and its rings: grid squares, stations, paths. */
public interface MapOverlay {
    void draw(Canvas canvas, MapFrame frame);
}
