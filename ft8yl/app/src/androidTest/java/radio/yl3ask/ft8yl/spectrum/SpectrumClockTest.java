package radio.yl3ask.ft8yl.spectrum;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SpectrumClockTest {
    @Test
    public void aLateBurstAfterAFreezeKeepsTheSampleClock() {
        // One UI froze the app for 1.5 s; the backlog's first chunk is stamped 0.5 s late.
        assertFalse(SpectrumListener.lostSampleClock(10_500, 10_000, 10_500, 10_500));
    }

    @Test
    public void lastingLatenessResyncs() {
        // Samples were lost: arrivals stay late after any backlog would have drained.
        assertTrue(SpectrumListener.lostSampleClock(10_500, 10_000, 10_000, 10_500));
    }

    @Test
    public void audioArrivingBeforeItsSampleTimeResyncs() {
        assertTrue(SpectrumListener.lostSampleClock(10_000, 10_400, -1, 10_000));
    }

    @Test
    public void theWaterfallWaitsOutAFreezeBeforeDrawingSilence() {
        assertFalse(SpectrumListener.silentFor(1_500));
        assertTrue(SpectrumListener.silentFor(2_000));
    }
}
