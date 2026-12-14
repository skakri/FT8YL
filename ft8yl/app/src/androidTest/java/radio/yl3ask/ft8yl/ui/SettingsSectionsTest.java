package radio.yl3ask.ft8yl.ui;

import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.FragmentConfigBinding;
import static org.junit.Assert.*;

public class SettingsSectionsTest {
    @Test public void tabsScrollToSectionAndDetach() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            ContextThemeWrapper context = new ContextThemeWrapper(runner.getTargetContext(), R.style.Theme_FT8YL);
            FragmentConfigBinding ui = FragmentConfigBinding.inflate(LayoutInflater.from(context));
            SettingsSections.bind(ui, null);
            View root = ui.getRoot();
            root.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 640, 800);
            assertEquals(4, ui.settingsTabs.getTabCount());
            ui.settingsTabs.getTabAt(1).select();
            int y = ui.scrollView3.getScrollY();
            assertTrue(y > 0);
            Bundle saved = new Bundle();
            SettingsSections.save(ui, saved);
            assertTrue(saved.containsKey("settingsCard"));
            SettingsSections.detach(ui);
            ui.settingsTabs.getTabAt(0).select();
            assertEquals(y, ui.scrollView3.getScrollY());
        });
    }
}
