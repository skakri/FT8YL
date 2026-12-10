package radio.yl3ask.ft8yl.digibrig;

import java.io.IOException;
import java.util.concurrent.locks.LockSupport;

/** Timed 48 kHz mono FT8/FT4 PCM transmission; call only on a worker thread. */
public final class TransmitAudio {
    static final int FRAME_SAMPLES = 480;
    static final long FRAME_NANOS = 10_000_000L;
    // Leave time for the router's network jitter and audio playback buffers.
    static final long DRAIN_NANOS = 250_000_000L;
    // A stall this long means the phone froze. Kept under the router's 2 s PTT lease: a shorter
    // freeze only loses the audio it skipped, which FT8 decoding can often absorb.
    private static final long MAX_LATENESS_NANOS = 1_800_000_000L;
    // Android throttles a backgrounded app now and then. A stall the router's buffer can absorb is
    // caught up by sending the late frames at once, keeping the waveform continuous. The router
    // holds only 30-40 ms, so a longer stall drains it and a catch-up would only shift the rest
    // late; its frames are skipped instead and the router resumes on time.
    private static final long MAX_CATCH_UP_NANOS = 30_000_000L;

    public interface Sink {
        boolean hasWatchdog() throws IOException;
        void key() throws IOException;
        void send(byte[] pcm) throws IOException;
        void unkey() throws IOException;
    }

    public interface TimingObserver {
        void onTiming(int frames, long maxWakeNanos, long maxFrameNanos, long maxSendNanos);
    }

    interface Clock {
        long now();
        void await(long deadline) throws IOException;
    }

    private static final class MonotonicClock implements Clock {
        @Override public long now() { return System.nanoTime(); }
        @Override public void await(long deadline) throws IOException {
            while (true) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Transmission interrupted");
                long remaining = deadline - now();
                if (remaining <= 0) return;
                LockSupport.parkNanos(remaining);
            }
        }
    }

    private TransmitAudio() { }

    public static void send(float[] samples, float gain, int pttDelayMillis,
                            Sink sink) throws IOException {
        send(samples, gain, pttDelayMillis, sink, new MonotonicClock(), null);
    }

    public static void send(float[] samples, float gain, int pttDelayMillis,
                            Sink sink, TimingObserver observer) throws IOException {
        send(samples, gain, pttDelayMillis, sink, new MonotonicClock(), observer);
    }

    static void send(float[] samples, float gain, int pttDelayMillis,
                     Sink sink, Clock clock) throws IOException {
        send(samples, gain, pttDelayMillis, sink, clock, null);
    }

    static void send(float[] samples, float gain, int pttDelayMillis,
                     Sink sink, Clock clock, TimingObserver observer) throws IOException {
        if (samples == null || samples.length == 0 || gain < 0 || gain > 1
                || Float.isNaN(gain) || pttDelayMillis < 0 || pttDelayMillis > 5000
                || sink == null) {
            throw new IllegalArgumentException("Invalid transmission parameters");
        }
        for (float sample : samples) {
            if (Float.isNaN(sample) || Float.isInfinite(sample))
                throw new IllegalArgumentException("Audio contains non-finite samples");
        }
        if (!sink.hasWatchdog()) throw new IOException("Router does not support the CAT PTT watchdog");
        if (Thread.currentThread().isInterrupted()) throw new IOException("Transmission interrupted");
        boolean attemptedKey = false;
        Throwable failure = null;
        int frames = 0;
        long maxWake = 0, maxFrame = 0, maxSend = 0;
        try {
            // A partial key command can still reach the router if key() fails.
            attemptedKey = true;
            sink.key();
            long firstFrame = clock.now() + pttDelayMillis * 1_000_000L;
            long deadline = firstFrame;
            for (int offset = 0; offset < samples.length; offset += FRAME_SAMPLES) {
                clock.await(deadline);
                long lateness = clock.now() - deadline;
                maxWake = Math.max(maxWake, lateness);
                if (lateness > MAX_LATENESS_NANOS)
                    throw new IOException("Transmit audio fell behind its clock by "
                            + (lateness / 1_000_000L) + " ms at frame " + (offset / FRAME_SAMPLES));
                if (lateness > MAX_CATCH_UP_NANOS) {
                    long skipped = lateness / FRAME_NANOS;
                    offset += (int) skipped * FRAME_SAMPLES;
                    deadline += skipped * FRAME_NANOS;
                    if (offset >= samples.length) break;
                }
                long frameStart = clock.now();
                byte[] pcm = frame(samples, offset, gain);
                long sendStart = clock.now();
                maxFrame = Math.max(maxFrame, sendStart - frameStart);
                try {
                    sink.send(pcm);
                } finally {
                    maxSend = Math.max(maxSend, clock.now() - sendStart);
                }
                frames++;
                deadline += FRAME_NANOS;
            }
            clock.await(deadline + DRAIN_NANOS);
        } catch (IOException | RuntimeException | Error error) {
            failure = error;
            throw error;
        } finally {
            try {
                if (attemptedKey) {
                    try { sink.unkey(); }
                    catch (IOException error) {
                        if (failure != null) failure.addSuppressed(error);
                        else throw error;
                    }
                }
            } finally {
                if (observer != null) {
                    try { observer.onTiming(frames, maxWake, maxFrame, maxSend); }
                    catch (RuntimeException ignored) { }
                }
            }
        }
    }

    static byte[] frame(float[] samples, int offset, float gain) {
        byte[] pcm = new byte[FRAME_SAMPLES * 2];
        int count = Math.min(FRAME_SAMPLES, samples.length - offset);
        for (int i = 0; i < count; i++) {
            float scaled = samples[offset + i] * gain;
            int value = Math.max(-32768, Math.min(32767, Math.round(scaled * 32768f)));
            pcm[2 * i] = (byte) value;
            pcm[2 * i + 1] = (byte) (value >>> 8);
        }
        return pcm;
    }
}
