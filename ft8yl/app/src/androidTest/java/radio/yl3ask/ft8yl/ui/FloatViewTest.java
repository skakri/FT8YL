package radio.yl3ask.ft8yl.ui;

import static org.junit.Assert.assertEquals;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import radio.yl3ask.ft8yl.floatview.FloatView;

public class FloatViewTest {
    @Test
    public void theButtonsStayAboveTheShelfAndReturn() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            FloatView view = new FloatView(InstrumentationRegistry.getInstrumentation().getTargetContext(), 32);
            view.layout(0, 500, 50, 600);
            view.keepAbove(400);
            assertEquals(300, view.getY(), 0);
            // Laid out again elsewhere while raised.
            view.layout(0, 450, 50, 550);
            view.keepAbove(350);
            assertEquals(250, view.getY(), 0);
            view.keepAbove(Float.MAX_VALUE);
            assertEquals(450, view.getY(), 0);
        });
    }
}
