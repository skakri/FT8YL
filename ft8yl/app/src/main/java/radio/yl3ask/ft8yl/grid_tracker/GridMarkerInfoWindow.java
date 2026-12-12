package radio.yl3ask.ft8yl.grid_tracker;

import android.annotation.SuppressLint;

import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.OverlayWithIW;
import org.osmdroid.views.overlay.infowindow.InfoWindow;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.ui.ToastMessage;

/** Info window for a CQ station in the grid tracker, with a button to call it. */
public class GridMarkerInfoWindow extends InfoWindow {
    @SuppressLint("ClickableViewAccessibility")
    public GridMarkerInfoWindow(MainViewModel mainViewModel, int layoutResId, MapView mapView, Ft8Message msg) {
        super(layoutResId, mapView);
        if (msg.fromCq || msg.fromItu || msg.fromDxcc) {
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                    R.string.tracker_new_zone_found), msg.getMessageText()));
        }
        TrackerPopups.styleCq(mView, msg, mainViewModel);
        mView.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) close();
            return true;
        });
    }

    @Override
    public void onOpen(Object item) {
        OverlayWithIW overlay = (OverlayWithIW) item;
        TrackerPopups.setCqTexts(mView, overlay.getTitle(), overlay.getSnippet(), overlay.getSubDescription());
    }

    @Override
    public void onClose() { }
}
