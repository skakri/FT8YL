package radio.yl3ask.ft8yl.wave;

/**
 * The last few seconds of received audio, indexed by a sample clock. A slot capture that starts
 * late (One UI pauses an app for 1-3 s as it leaves the foreground) takes its audio from here,
 * from the moment the slot began, instead of from whenever its callback ran.
 *
 * <p>The clock maps a sample index to the monotonic time it usually arrives at: a slow average of
 * the delivery delay, which is what an on-time capture starting "now" has always used (slot timing
 * and the decoder's Δt are calibrated to it). An arrival far off that average is a freeze and its
 * catch-up, and is left out. Arrivals that stay off for {@link #RESETTLE_MS} mean the stream
 * really shifted (a reconnect, lost input, a new network path), and the clock jumps to them.
 * Not thread-safe; HamRecorder calls it under its own lock.
 */
final class AudioHistory {
    static final long TOLERANCE_MS = 100;
    static final long RESETTLE_MS = 3_000;
    /** Weight of each delivery in the average; at 10 ms chunks the average spans about 2 s. */
    static final double SMOOTHING = 0.005;

    private final int rate;
    private final float[] ring;
    private long total;
    private double anchor = Double.NaN; // monotonic ms at which sample 0 would have arrived
    private long offSince = -1;

    AudioHistory(int rate, int seconds) {
        this.rate = rate;
        this.ring = new float[rate * seconds];
    }

    void append(float[] data, int length, long monoMs) {
        for (int i = 0; i < length; i++) ring[(int) ((total + i) % ring.length)] = data[i];
        total += length;
        double observed = monoMs - total * 1000.0 / rate;
        if (Double.isNaN(anchor)) {
            anchor = observed;
        } else if (Math.abs(observed - anchor) <= TOLERANCE_MS) {
            anchor += (observed - anchor) * SMOOTHING;
            offSince = -1;
        } else if (offSince < 0) {
            offSince = monoMs;
        } else if (monoMs - offSince >= RESETTLE_MS) {
            anchor = observed;
            offSince = -1;
        }
    }

    long total() { return total; }

    /** The index of the sample captured at {@code monoMs}, kept within the stored history. */
    long indexAt(long monoMs) {
        if (Double.isNaN(anchor)) return total;
        long index = Math.round((monoMs - anchor) * rate / 1000.0);
        return Math.max(index, Math.max(0, total - ring.length));
    }

    /** Copies stored samples from {@code from} up to the newest one. */
    float[] since(long from) {
        float[] copy = new float[(int) Math.max(0, total - from)];
        for (int i = 0; i < copy.length; i++) copy[i] = ring[(int) ((from + i) % ring.length)];
        return copy;
    }
}
