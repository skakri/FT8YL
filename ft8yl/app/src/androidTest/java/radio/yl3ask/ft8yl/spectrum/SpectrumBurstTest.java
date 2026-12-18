package radio.yl3ask.ft8yl.spectrum;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import radio.yl3ask.ft8yl.wave.HamRecorder;

public class SpectrumBurstTest {
    private static final int CHUNK = 240; // 20 ms at 12 kHz

    private static float[] tone(int chunk) {
        float[] x = new float[CHUNK];
        for (int i = 0; i < CHUNK; i++) x[i] = 0.1f * (float) Math.sin(2 * Math.PI * 1500 * (chunk * CHUNK + i) / 12000.0);
        return x;
    }

    private static boolean blank(int[] bins) {
        for (int b : bins) if (b != 0) return false;
        return true;
    }

    @Test
    public void aBacklogAfterAFreezeFillsItsRows() throws Exception {
        HamRecorder recorder = new HamRecorder(null);
        recorder.setDataFromLan();
        recorder.startRecord();
        SpectrumListener listener = new SpectrumListener(recorder, () -> true, () -> null);
        try {
            int chunk = 0;
            for (int i = 0; i < 50; i++) { recorder.doOnWaveDataReceived(CHUNK, tone(chunk++)); Thread.sleep(20); }
            // One UI froze the app for 1.2 s; the audio of that time then arrives in one block.
            Thread.sleep(1200);
            float[] backlog = new float[60 * CHUNK];
            for (int i = 0; i < 60; i++) System.arraycopy(tone(chunk++), 0, backlog, i * CHUNK, CHUNK);
            recorder.doOnWaveDataReceived(backlog.length, backlog);
            for (int i = 0; i < 25; i++) { recorder.doOnWaveDataReceived(CHUNK, tone(chunk++)); Thread.sleep(20); }
            Thread.sleep(500);
            List<SpectrumListener.Frame> frames = listener.framesAfter(0);
            assertTrue("too few rows: " + frames.size(), frames.size() > 100);
            int blanks = 0;
            for (SpectrumListener.Frame frame : frames) if (blank(frame.bins)) blanks++;
            assertEquals("blank rows among " + frames.size(), 0, blanks);
        } finally {
            listener.close();
        }
    }
}
