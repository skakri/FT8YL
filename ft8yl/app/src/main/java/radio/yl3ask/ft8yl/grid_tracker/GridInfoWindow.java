package radio.yl3ask.ft8yl.grid_tracker;

import android.annotation.SuppressLint;

import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.OverlayWithIW;
import org.osmdroid.views.overlay.infowindow.InfoWindow;

import radio.yl3ask.ft8yl.Ft8Message;

/**
 * Info window for each line in the grid tracker. Shows zone icons; QSOs involving me are shown in red.
 * @author BGY70Z
 * @date 2023-03-20
 */
public class GridInfoWindow extends InfoWindow {
    @SuppressLint("ClickableViewAccessibility")
    public GridInfoWindow(int layoutResId, MapView mapView, Ft8Message msg) {
        super(layoutResId, mapView);
        TrackerPopups.stylePath(mView, msg);
        mView.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) close();
            return true;
        });
    }

    @Override
    public void onOpen(Object item) {
        OverlayWithIW overlay = (OverlayWithIW) item;
        TrackerPopups.setPathTexts(mView, overlay.getTitle(), overlay.getSnippet(), overlay.getSubDescription());
    }

    @Override
    public void onClose() { }
}
