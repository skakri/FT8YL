package radio.yl3ask.ft8yl.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WaterfallLabelTest {
    @Test
    public void aLabelShrinksToItsSlotButStaysReadable() {
        assertEquals(1f, WaterfallView.labelScale(100, 300), 0f);
        assertEquals(0.8f, WaterfallView.labelScale(100, 80), 0.001f);
        assertEquals(6f / 11, WaterfallView.labelScale(100, 10), 0.001f);
    }
}
