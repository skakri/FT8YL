package radio.yl3ask.ft8yl.map;

import android.graphics.Canvas;

/** Content drawn over the base map: grid squares below its lines, stations and paths above. */
public interface MapOverlay {
    /** Filled areas, under the coastlines and rings. */
    void drawAreas(Canvas canvas, MapFrame frame);

    void draw(Canvas canvas, MapFrame frame);
}
