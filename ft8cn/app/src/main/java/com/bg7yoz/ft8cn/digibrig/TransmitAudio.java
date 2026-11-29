package com.bg7yoz.ft8cn.digibrig;

import java.io.IOException;
import java.util.concurrent.locks.LockSupport;

/** Timed 48 kHz mono FT8/FT4 PCM transmission; call only on a worker thread. */
public final class TransmitAudio {
    static final int FRAME_SAMPLES = 480;
    static final long FRAME_NANOS = 10_000_000L;
    // Leave time for the router's network jitter and audio playback buffers.
    static final long DRAIN_NANOS = 250_000_000L;
    private static final long MAX_LATENESS_NANOS = 50_000_000L;

    public interface Sink {
        boolean hasWatchdog() throws IOException;
        void key(byte[] on, byte[] off) throws IOException;
        void send(byte[] pcm) throws IOException;
        void unkey() throws IOException;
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
                            byte[] on, byte[] off, Sink sink) throws IOException {
        send(samples, gain, pttDelayMillis, on, off, sink, new MonotonicClock());
    }

    static void send(float[] samples, float gain, int pttDelayMillis,
                     byte[] on, byte[] off, Sink sink, Clock clock) throws IOException {
        if (samples == null || samples.length == 0 || gain < 0 || gain > 1
                || Float.isNaN(gain) || pttDelayMillis < 0 || pttDelayMillis > 5000
                || on == null || on.length == 0 || off == null || off.length == 0) {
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
        try {
            // A partial key command can still reach the router if key() fails.
            attemptedKey = true;
            sink.key(on, off);
            long firstFrame = clock.now() + pttDelayMillis * 1_000_000L;
            long deadline = firstFrame;
            for (int offset = 0; offset < samples.length; offset += FRAME_SAMPLES) {
                clock.await(deadline);
                long lateness = clock.now() - deadline;
                if (lateness > MAX_LATENESS_NANOS)
                    throw new IOException("Transmit audio fell behind its clock by "
                            + (lateness / 1_000_000L) + " ms at frame " + (offset / FRAME_SAMPLES));
                sink.send(frame(samples, offset, gain));
                deadline += FRAME_NANOS;
            }
            clock.await(deadline + DRAIN_NANOS);
        } catch (IOException | RuntimeException | Error error) {
            failure = error;
            throw error;
        } finally {
            if (attemptedKey) {
                try { sink.unkey(); }
                catch (IOException error) {
                    if (failure != null) failure.addSuppressed(error);
                    else throw error;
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
