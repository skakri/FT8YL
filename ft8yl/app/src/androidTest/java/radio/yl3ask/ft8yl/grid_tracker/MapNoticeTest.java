package radio.yl3ask.ft8yl.grid_tracker;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.ActivityGridTrackerMainBinding;

import static org.junit.Assert.*;

public class MapNoticeTest {
    private Intent opened;

    private ActivityGridTrackerMainBinding create(Context context, SharedPreferences prefs, int right, int bottom) {
        ActivityGridTrackerMainBinding ui = ActivityGridTrackerMainBinding.inflate(LayoutInflater.from(context));
        MapNotice.bind(ui, prefs).give(0, right, bottom);
        assertEquals(View.GONE, ui.mapNotice.getVisibility());
        ui.azimuthalMap.setLegend(0, "7.074 MHz short path: green likely open, amber less likely. Effective flux 82 KC2G 10:40 UTC, GloTEC 10:15 UTC, GIRO 10:40 UTC");
        ui.azimuthalMap.setLegend(1, context.getString(R.string.tracker_spots_credit));
        ui.azimuthalMap.setLegend(2, context.getString(R.string.aurora_forecast, "11:45"));
        return ui;
    }

    private void layout(ActivityGridTrackerMainBinding ui, int w, int h, int right, int bottom) {
        View root = ui.getRoot();
        float dp = root.getResources().getDisplayMetrics().density;
        int width = Math.round(w * dp), height = Math.round(h * dp);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        assertTrue(ui.mapNotice.getWidth() > 0 && ui.mapNotice.getHeight() > 0);
        assertTrue(ui.mapNotice.getRight() <= width - right);
        assertTrue(ui.mapNotice.getBottom() <= height - bottom);
        assertTrue(ui.mapNotice.getTop() >= ui.trackerSampleLayout.getBottom());
        if (ui.propotrackLink.getVisibility() == View.VISIBLE)
            assertTrue(ui.propotrackLink.getRight() <= ui.mapNotice.getWidth());
    }

    @Test public void linkAndCollapseAreIndependentAcrossRecreation() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            Context context = new ContextThemeWrapper(runner.getTargetContext(), R.style.Theme_FT8YL) {
                @Override public void startActivity(Intent intent) { opened = intent; }
            };
            SharedPreferences prefs = context.getSharedPreferences("notice_test", Context.MODE_PRIVATE);
            prefs.edit().clear().apply();
            int gap = Math.round(20 * context.getResources().getDisplayMetrics().density);
            ActivityGridTrackerMainBinding ui = create(context, prefs, 0, gap);
            layout(ui, 320, 640, 0, gap);
            assertEquals(View.VISIBLE, ui.noticeDetails.getVisibility());
            ui.propotrackLink.performClick();
            assertEquals(Intent.ACTION_VIEW, opened.getAction());
            assertTrue(opened.hasCategory(Intent.CATEGORY_BROWSABLE));
            assertEquals("https://propo.yl3ask.radio/", opened.getDataString());
            assertEquals(View.VISIBLE, ui.noticeDetails.getVisibility());
            int height = ui.mapNotice.getHeight();
            ui.noticeText.performClick();
            ui.azimuthalMap.setLegend(0, "Updated conditions");
            layout(ui, 320, 640, 0, gap);
            assertTrue(ui.mapNotice.getHeight() < height);
            assertEquals(View.GONE, ui.noticeDetails.getVisibility());
            ui = create(context, prefs, 17 * gap, 0);
            layout(ui, 640, 320, 17 * gap, 0);
            assertEquals(View.GONE, ui.noticeDetails.getVisibility());
            ui.noticeToggle.performClick();
            layout(ui, 640, 320, 17 * gap, 0);
            assertEquals(View.VISIBLE, ui.noticeDetails.getVisibility());
            assertEquals(View.VISIBLE, ui.propotrackLink.getVisibility());
            ui.azimuthalMap.setLegend(0, null);
            assertEquals(View.GONE, ui.propotrackLink.getVisibility());
            assertEquals(View.VISIBLE, create(context, prefs, 0, gap).noticeDetails.getVisibility());
            prefs.edit().clear().apply();
        });
    }
}
