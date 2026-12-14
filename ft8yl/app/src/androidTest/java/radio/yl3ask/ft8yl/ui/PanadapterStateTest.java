package radio.yl3ask.ft8yl.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.lifecycle.SavedStateHandle;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class PanadapterStateTest {
    @Test public void zoomRestoresWithoutRadio() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            SavedStateHandle state = new SavedStateHandle();
            state.set("iq.offset", 2400f);
            state.set("iq.span", 20000);
            PanadapterView view = new PanadapterView(runner.getTargetContext(), null);
            view.restoreViewport(state);
            ViewGroup bar = (ViewGroup) view.getChildAt(1);
            for (int i = 0; i < bar.getChildCount(); i++) {
                View action = bar.getChildAt(i);
                if ("Zoom in".equals(action.getContentDescription())) action.performClick();
            }
            PanadapterView restored = new PanadapterView(runner.getTargetContext(), null);
            restored.restoreViewport(state);
            ViewGroup controls = (ViewGroup) restored.getChildAt(1);
            TextView label = (TextView) controls.getChildAt(1);
            assertEquals("10.0 kHz  ·  +2.4 kHz", label.getText().toString());
        });
    }
}
