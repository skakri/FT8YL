package radio.yl3ask.ft8yl.spectrum;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The audio being transmitted, for the spectrum ruler: one row per symbol, as a DFT of the sent
 * waveform at a quarter of the tone spacing around the signal. Nothing else is in the sent audio,
 * so the few bins near the tones are the whole picture.
 */
public final class TxSpectrogram {
    private static final double RANGE_DB = 40;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "tx-spectrogram");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile TxSpectrogram current;

    /** Brightness 0-1 per bin, one row per symbol. */
    public final float[][] rows;
    /** Audio frequency of bin 0 and the bin spacing, relative to the TX dial. */
    public final float lowHz, stepHz;
    /** TX dial minus RX dial: where this audio lands on the receive axis. */
    public final long dialOffsetHz;
    /** Sent through split or Fake It, even when the dial needed no offset for this tone. */
    public final boolean split;
    /** Monotonic time of the first sample on air, and the symbol length. */
    public final long startMs, symbolMs;

    private TxSpectrogram(float[][] rows, float lowHz, float stepHz, long dialOffsetHz, boolean split,
                          long startMs, long symbolMs) {
        this.rows = rows;
        this.split = split;
        this.lowHz = lowHz;
        this.stepHz = stepHz;
        this.dialOffsetHz = dialOffsetHz;
        this.startMs = startMs;
        this.symbolMs = symbolMs;
    }

    public static TxSpectrogram current() { return current; }

    private static long generation;

    public static synchronized void clear() { generation++; current = null; }

    /** Compute in the background, so the transmission is never delayed by it. */
    public static synchronized void publish(float[] samples, int rate, float toneHz, boolean ft4, long dialOffsetHz,
                               boolean split, long startMs) {
        current = null;
        long request = ++generation;
        worker.execute(() -> {
            TxSpectrogram result = compute(samples, rate, toneHz, ft4, dialOffsetHz, split, startMs);
            synchronized (TxSpectrogram.class) {
                if (request == generation) current = result;
            }
        });
    }

    static TxSpectrogram compute(float[] samples, int rate, float toneHz, boolean ft4, long dialOffsetHz,
                                 boolean split, long startMs) {
        double spacing = ft4 ? 20.833 : 6.25, symbolSeconds = ft4 ? 0.048 : 0.16;
        int tones = ft4 ? 4 : 8;
        int length = (int) Math.round(symbolSeconds * rate);
        float step = (float) (spacing / 4);
        float low = (float) (toneHz - 2 * spacing);
        int bins = (int) Math.ceil((tones + 3) * spacing / step);
        int count = samples.length / length;
        float[][] rows = new float[count][bins];
        double[] window = new double[length];
        for (int n = 0; n < length; n++) window[n] = 0.5 - 0.5 * Math.cos(2 * Math.PI * n / length);
        double peak = 1e-12;
        for (int row = 0; row < count; row++) {
            int offset = row * length;
            for (int bin = 0; bin < bins; bin++) {
                // Goertzel: the power at one frequency over this symbol.
                double coefficient = 2 * Math.cos(2 * Math.PI * (low + bin * step) / rate);
                double previous = 0, older = 0;
                for (int n = 0; n < length; n++) {
                    double next = samples[offset + n] * window[n] + coefficient * previous - older;
                    older = previous;
                    previous = next;
                }
                double power = previous * previous + older * older - coefficient * previous * older;
                rows[row][bin] = (float) power;
                peak = Math.max(peak, power);
            }
        }
        for (float[] row : rows) {
            for (int bin = 0; bin < bins; bin++) {
                double db = 10 * Math.log10(Math.max(row[bin], 1e-30) / peak);
                row[bin] = (float) Math.max(0, 1 + db / RANGE_DB);
            }
        }
        return new TxSpectrogram(rows, low, step, dialOffsetHz, split, startMs, Math.round(symbolSeconds * 1000));
    }
}
