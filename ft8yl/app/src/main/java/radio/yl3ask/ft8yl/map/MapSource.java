package radio.yl3ask.ft8yl.map;

import android.graphics.Canvas;

/**
 * A base map for the azimuthal map: what is drawn inside the rim, under rings, grid squares,
 * stations and paths, which are the same on every source.
 */
public interface MapSource {
    /** Saved in the tracker settings. */
    String id();

    void draw(Canvas canvas, MapFrame frame);

    /** Coastlines and borders, drawn over the forecast, night and grid squares to stay visible. */
    default void drawLines(Canvas canvas, MapFrame frame) { }
}
