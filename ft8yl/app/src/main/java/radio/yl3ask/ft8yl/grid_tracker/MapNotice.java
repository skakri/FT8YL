package radio.yl3ask.ft8yl.grid_tracker;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;

import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.ActivityGridTrackerMainBinding;
import radio.yl3ask.ft8yl.ui.SplitPane;

/** Map credits and observations stay above the message pane, even when it moves. */
final class MapNotice {
    private static final String COLLAPSED = "tracker_notice_collapsed";

    private final ActivityGridTrackerMainBinding ui;
    private boolean collapsed, hasPropotrack;

    static SplitPane.Room bind(ActivityGridTrackerMainBinding ui, SharedPreferences prefs) {
        return new MapNotice(ui, prefs).attach(prefs);
    }

    private MapNotice(ActivityGridTrackerMainBinding ui, SharedPreferences prefs) {
        this.ui = ui;
        collapsed = prefs.getBoolean(COLLAPSED, false);
    }

    private SplitPane.Room attach(SharedPreferences prefs) {
        Context context = ui.mapNotice.getContext();
        int gap = Math.round(8 * context.getResources().getDisplayMetrics().density);
        ui.mapNotice.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                ui.azimuthalMap.setLegendHeight(b - t + gap));
        ui.azimuthalMap.setLegendListener((text, propotrack) -> {
            ui.noticeText.setText(text);
            ui.mapNotice.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            if (text.isEmpty()) ui.azimuthalMap.setLegendHeight(0);
            hasPropotrack = propotrack;
            show();
        });
        View.OnClickListener toggle = v -> {
            collapsed = !collapsed;
            prefs.edit().putBoolean(COLLAPSED, collapsed).apply();
            show();
        };
        ui.noticeToggle.setOnClickListener(toggle);
        ui.noticeText.setOnClickListener(toggle);
        ui.propotrackLink.setOnClickListener(v -> {
            Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse("https://propo.yl3ask.radio/"))
                    .addCategory(Intent.CATEGORY_BROWSABLE);
            try {
                context.startActivity(browser);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(context, R.string.tracker_no_browser, Toast.LENGTH_SHORT).show();
            }
        });
        SplitPane.Room margins = SplitPane.margins(ui.mapNotice);
        return (start, end, bottom) -> margins.give(start + gap, end + gap, bottom + gap);
    }

    private void show() {
        ui.noticeDetails.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        ui.propotrackLink.setVisibility(hasPropotrack && !collapsed ? View.VISIBLE : View.GONE);
        ui.noticeToggle.setCompoundDrawablesWithIntrinsicBounds(
                collapsed ? R.drawable.lucide_chevron_up : R.drawable.lucide_chevron_down, 0, 0, 0);
        ui.noticeToggle.setContentDescription(ui.getRoot().getContext().getString(
                collapsed ? R.string.tracker_expand_info : R.string.tracker_collapse_info));
    }
}
