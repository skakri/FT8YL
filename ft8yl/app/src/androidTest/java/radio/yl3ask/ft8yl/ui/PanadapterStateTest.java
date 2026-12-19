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
            assertEquals("10.0 kHz, +2.4 kHz", label.getText().toString());
        });
    }

    @Test public void liveTraceAndBackfillStayAlignedAfterPanAndResize() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            PanadapterView view = new PanadapterView(runner.getTargetContext(), null);
            PanadapterView.Plot plot = (PanadapterView.Plot) view.getChildAt(0);
            plot.layout(0, 0, 1080, 1800);
            byte[] batch = new byte[4 + 3 * 1080];
            batch[1] = 1;
            batch[3] = 2;
            batch[4] = 121;
            batch[4 + 1080] = 96;
            batch[4 + 2160] = 64;
            plot.append(batch, 20000, 1250.25f);
            assertEquals(3, plot.count);
            assertEquals(plot.colors[121], plot.image.getPixel(0, plot.head));
            assertEquals(plot.colors[96], plot.image.getPixel(0, 0));
            assertEquals(plot.colors[64], plot.image.getPixel(0, 1));
            assertTrue(plot.target[0] < plot.target[1]);
            for (int i = 0; i < 390; i++) plot.append(new byte[1084], 20000, 1250.25f);
            assertEquals(384, plot.count);
            plot.append(batch, 20000, -1000f);
            assertEquals(3, plot.count);
            assertEquals(-1000f, plot.imageOffset, 0f);
            plot.layout(0, 0, 2400, 1080);
            assertEquals(2048, plot.pixels.length);
            assertEquals(0, plot.count);
            plot.append(new byte[2052], 2500, 1250f);
            assertEquals(1, plot.count);
            plot.layout(0, 0, 2400, 900);
            assertEquals(1, plot.count);
        });
    }
}
