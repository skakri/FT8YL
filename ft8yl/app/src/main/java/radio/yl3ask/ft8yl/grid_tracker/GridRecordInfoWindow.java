package radio.yl3ask.ft8yl.grid_tracker;

import android.annotation.SuppressLint;

import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.OverlayWithIW;
import org.osmdroid.views.overlay.infowindow.InfoWindow;

/** Info window for a logged QSO's line in the grid tracker. */
public class GridRecordInfoWindow extends InfoWindow {
    @SuppressLint("ClickableViewAccessibility")
    public GridRecordInfoWindow(int layoutResId, MapView mapView) {
        super(layoutResId, mapView);
        mView.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) close();
            return true;
        });
    }

    @Override
    public void onOpen(Object item) {
        OverlayWithIW overlay = (OverlayWithIW) item;
        TrackerPopups.setRecordTexts(mView, overlay.getTitle(), overlay.getSnippet(), overlay.getSubDescription());
    }

    @Override
    public void onClose() { }
}
