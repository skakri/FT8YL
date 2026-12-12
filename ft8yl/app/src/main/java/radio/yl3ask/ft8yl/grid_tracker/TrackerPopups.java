package radio.yl3ask.ft8yl.grid_tracker;

import android.graphics.Paint;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;

/**
 * Fills the grid tracker's popup layouts, for the classic map's info windows and the azimuthal
 * map's popups alike.
 */
final class TrackerPopups {
    private TrackerPopups() { }

    /** A path between two stations (tracker_grid_info_win). */
    static void stylePath(View root, Ft8Message msg) {
        show(root, R.id.track_from_dxcc_image, msg.fromDxcc);
        show(root, R.id.track_from_itu_image, msg.fromItu);
        show(root, R.id.track_from_cq_image, msg.fromCq);
        show(root, R.id.track_to_dxcc_image, msg.toDxcc);
        show(root, R.id.track_to_itu_image, msg.toItu);
        show(root, R.id.track_to_cq_image, msg.toCq);
        styleTitle(root, root.findViewById(R.id.trackerGridInfoConstraintLayout),
                root.findViewById(R.id.tracker_info_bubble_title), msg);
    }

    /** A CQ station (tracker_cq_marker_info_win), with a button to call it now. */
    static void styleCq(View root, Ft8Message msg, MainViewModel mainViewModel) {
        show(root, R.id.track_marker_from_dxcc_image, msg.fromDxcc);
        show(root, R.id.track_marker_from_itu_image, msg.fromItu);
        show(root, R.id.track_marker_from_cq_image, msg.fromCq);
        View layout = root.findViewById(R.id.trackerMarkerConstraintLayout);
        if (msg.fromCq || msg.fromItu || msg.fromDxcc) { // a zone not worked yet
            layout.setBackground(root.getContext().getDrawable(R.drawable.tracker_new_cq_info_win_style));
        }
        styleTitle(root, layout, root.findViewById(R.id.tracker_marker_info_bubble_title), msg);
        ImageButton call = root.findViewById(R.id.callThisImageButton);
        if (GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom())) call.setVisibility(View.GONE);
        call.setOnClickListener(v -> callNow(mainViewModel, msg));
    }

    static void setPathTexts(View root, String title, String snippet, String sub) {
        setTexts(root, R.id.tracker_info_bubble_title, R.id.tracker_info_bubble_description,
                R.id.tracker_info_bubble_subdescription, title, snippet, sub);
    }

    static void setCqTexts(View root, String title, String snippet, String sub) {
        setTexts(root, R.id.tracker_marker_info_bubble_title, R.id.tracker_marker_info_bubble_description,
                R.id.tracker_marker_info_bubble_subdescription, title, snippet, sub);
    }

    /** A logged QSO or a grid square (tracker_record_info_win). */
    static void setRecordTexts(View root, String title, String snippet, String sub) {
        setTexts(root, R.id.tracker_rec_info_bubble_title, R.id.tracker_rec_info_bubble_description,
                R.id.tracker_rec_info_bubble_subdescription, title, snippet, sub);
    }

    /** Title, snippet and details of a logged QSO. */
    static String[] recordTexts(radio.yl3ask.ft8yl.log.QSLRecordStr r) {
        String snippet = String.format("%s %s",
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_freq), r.getFreq()),
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_band), r.getBand()));
        String details = String.format("%s\n%s\n%s  %s\n%s %s",
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_start_time), r.getTime_on()),
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_end_time), r.getTime_off()),
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_rst_rcvd), r.getRst_rcvd()),
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_rst_sent), r.getRst_sent()),
                String.format(GeneralVariables.getStringFromResource(R.string.qsl_mode), r.getMode()),
                r.getComment());
        return new String[]{String.format("%s--%s", r.getCall(), r.getStation_callsign()), snippet, details};
    }

    /** Calls the station that sent {@code msg} at once, enabling transmit if needed. */
    static void callNow(MainViewModel mainViewModel, Ft8Message msg) {
        if (!mainViewModel.ft8TransmitSignal.isActivated()) {
            mainViewModel.ft8TransmitSignal.setActivated(true);
            synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(msg); }
        }
        mainViewModel.ft8TransmitSignal.setTransmit(msg.getFromCallTransmitCallsign(), 1, msg.extraInfo);
        mainViewModel.ft8TransmitSignal.transmitNow();
        GeneralVariables.resetLaunchSupervision();
    }

    /** Worked on this band: struck through. Involving us: red; worked on another band: tinted. */
    private static void styleTitle(View root, View layout, TextView title, Ft8Message msg) {
        if (GeneralVariables.checkQSLCallsign(msg.getCallsignFrom())) {
            title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            title.setPaintFlags(title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        }
        if (msg.inMyCall()) {
            layout.setBackground(root.getContext().getDrawable(R.drawable.tracker_new_cq_info_win_style));
            title.setTextColor(root.getContext().getColor(R.color.message_in_my_call_text_color));
        } else if (GeneralVariables.checkQSLCallsign_OtherBand(msg.getCallsignFrom())) {
            title.setTextColor(root.getContext().getColor(R.color.fromcall_is_qso_text_color));
        } else {
            title.setTextColor(root.getContext().getColor(R.color.message_text_color));
        }
    }

    private static void show(View root, int id, boolean visible) {
        root.findViewById(id).setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private static void setTexts(View root, int titleId, int snippetId, int subId,
                                 String title, String snippet, String sub) {
        ((TextView) root.findViewById(titleId)).setText(title == null ? "" : title);
        ((TextView) root.findViewById(snippetId)).setText(snippet == null ? "" : snippet);
        ((TextView) root.findViewById(subId)).setText(sub == null ? "" : sub);
    }
}
