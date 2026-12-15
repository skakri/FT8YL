package radio.yl3ask.ft8yl.digibrig;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class TransmitAudioTest {
    private static final class TestClock implements TransmitAudio.Clock {
        long time;
        long extra;
        public long now() { return time; }
        public void await(long deadline) { time = Math.max(time, deadline) + extra; }
    }
    private static final class TestSink implements TransmitAudio.Sink {
        boolean watchdog = true;
        boolean fail;
        long lead;
        int prefix;
        public int activatePrefix() {
            if (prefix != 0) events.add("go@" + clock.now());
            return prefix;
        }
        TransmitAudio.Clock clock;
        final List<Long> sentAt = new ArrayList<>();
        public long leadMillis() { return lead; }
        final List<String> events = new ArrayList<>();
        final List<byte[]> frames = new ArrayList<>();
        public boolean hasWatchdog() { return watchdog; }
        public void key() { events.add("key"); }
        public void send(byte[] pcm) throws IOException {
            events.add("audio");
            if (clock != null) sentAt.add(clock.now());
            if (fail) throw new IOException("send failed");
            frames.add(pcm);
        }
        public void unkey() { events.add("off"); }
    }
    public static void main(String[] args) throws Exception {
        float[] samples = new float[481];
        samples[0] = 1f; samples[1] = -1f; samples[480] = 0.5f;
        TestSink sink = new TestSink();
        TestClock clock = new TestClock();
        TransmitAudio.send(samples, 1f, 100, sink, clock);
        if (!sink.events.toString().equals("[key, audio, audio, off]")) throw new AssertionError(sink.events);
        if (sink.frames.size() != 2 || sink.frames.get(0).length != 960) throw new AssertionError("frame count");
        byte[] first = sink.frames.get(0), last = sink.frames.get(1);
        if ((first[0] & 255) != 255 || (first[1] & 255) != 127 || first[2] != 0 || (first[3] & 255) != 128)
            throw new AssertionError("PCM conversion");
        if (last[0] != 0 || last[1] != 64 || last[2] != 0 || last[959] != 0) throw new AssertionError("tail padding");
        if (clock.time != 370_000_000L) throw new AssertionError("incorrect send or drain timing: " + clock.time);
        TestSink unsupported = new TestSink(); unsupported.watchdog = false;
        try { TransmitAudio.send(samples, 1, 0, unsupported, new TestClock()); throw new AssertionError("unguarded PTT"); }
        catch (IOException expected) { if (!unsupported.events.isEmpty()) throw new AssertionError("keyed without watchdog"); }
        TestSink broken = new TestSink(); broken.fail = true;
        try { TransmitAudio.send(samples, 1, 0, broken, new TestClock()); throw new AssertionError("send accepted"); }
        catch (IOException expected) { if (!broken.events.toString().equals("[key, audio, off]")) throw new AssertionError(broken.events); }
        TestSink interrupted = new TestSink();
        Thread.currentThread().interrupt();
        try { TransmitAudio.send(samples, 1, 0, interrupted); throw new AssertionError("interrupted send accepted"); }
        catch (IOException expected) { if (!interrupted.events.isEmpty()) throw new AssertionError("keyed after cancellation"); }
        finally { Thread.interrupted(); }
        java.util.concurrent.CountDownLatch keyed = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch released = new java.util.concurrent.CountDownLatch(1);
        TransmitAudio.Sink cancelSink = new TransmitAudio.Sink() {
            public boolean hasWatchdog() { return true; }
            public void key() { keyed.countDown(); }
            public void send(byte[] pcm) { }
            public void unkey() { released.countDown(); }
        };
        Thread worker = new Thread(() -> {
            try { TransmitAudio.send(samples, 1, 5000, cancelSink); }
            catch (IOException expected) { }
        });
        worker.start();
        if (!keyed.await(2, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("not keyed");
        worker.interrupt();
        if (!released.await(2, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("not released after interruption");
        worker.join(2000);
        if (worker.isAlive()) throw new AssertionError("cancelled worker did not stop");
        // A short stall keeps transmitting and sends every frame.
        float[] longer = new float[480 * 10];
        TestSink stalled = new TestSink();
        TransmitAudio.Clock stallClock = new TransmitAudio.Clock() {
            long time; int waits;
            public long now() { return time; }
            public void await(long deadline) { time = Math.max(time, deadline) + (++waits == 3 ? 25_000_000L : 0); }
        };
        TransmitAudio.send(longer, 1, 0, stalled, stallClock);
        if (stalled.frames.size() != 10) throw new AssertionError("stall dropped " + (10 - stalled.frames.size()) + " frames");
        // A stall longer than the router can absorb skips the frames whose time passed.
        TestSink skipped = new TestSink();
        TransmitAudio.Clock skipClock = new TransmitAudio.Clock() {
            long time; int waits;
            public long now() { return time; }
            public void await(long deadline) { time = Math.max(time, deadline) + (++waits == 3 ? 150_000_000L : 0); }
        };
        TransmitAudio.send(new float[480 * 30], 1, 0, skipped, skipClock);
        if (skipped.frames.size() != 15) throw new AssertionError("long stall sent " + skipped.frames.size() + " frames");
        // A frozen phone still aborts and unkeys.
        TestSink late = new TestSink(); TestClock lateClock = new TestClock(); lateClock.extra = 2_000_000_000L;
        try { TransmitAudio.send(samples, 1, 0, late, lateClock); throw new AssertionError("late audio accepted"); }
        catch (IOException expected) {
            if (!late.events.toString().equals("[key, off]")) throw new AssertionError(late.events);
            if (!expected.getMessage().contains("2000 ms at frame 0")) throw new AssertionError(expected);
        }
        TestClock measuredClock = new TestClock();
        List<String> measuredEvents = new ArrayList<>();
        long[] measured = new long[4];
        TransmitAudio.Sink measuredSink = new TransmitAudio.Sink() {
            public boolean hasWatchdog() { return true; }
            public void key() { measuredEvents.add("key"); }
            public void send(byte[] pcm) { measuredClock.time += 13_000_000L; }
            public void unkey() { measuredEvents.add("off"); }
        };
        TransmitAudio.send(samples, 1, 0, measuredSink, measuredClock, (frames, wake, convert, send) -> {
            measuredEvents.add("metrics");
            measured[0] = frames; measured[1] = wake; measured[2] = convert; measured[3] = send;
        });
        if (!measuredEvents.toString().equals("[key, off, metrics]")) throw new AssertionError(measuredEvents);
        if (measured[0] != 2 || measured[1] != 3_000_000L || measured[3] != 13_000_000L)
            throw new AssertionError(java.util.Arrays.toString(measured));
        // With a 2 s lead a 1.5 s freeze loses nothing: the router plays what it holds.
        TestSink leading = new TestSink(); leading.lead = 2000;
        TransmitAudio.Clock freezeClock = new TransmitAudio.Clock() {
            long time; int waits;
            public long now() { return time; }
            public void await(long deadline) { time = Math.max(time, deadline) + (++waits == 600 ? 1_500_000_000L : 0); }
        };
        leading.clock = freezeClock;
        TransmitAudio.send(new float[480 * 1000], 1, 100, leading, freezeClock);
        if (leading.frames.size() != 1000) throw new AssertionError("lead lost " + (1000 - leading.frames.size()) + " frames");
        if (leading.sentAt.get(0) != 100_000_000L) throw new AssertionError("audio before the PTT delay");
        // The lead builds at twice real time, never in one burst.
        for (int i = 1; i < leading.sentAt.size(); i++)
            if (leading.sentAt.get(i) - leading.sentAt.get(i - 1) < TransmitAudio.LEAD_FRAME_SPACING_NANOS)
                throw new AssertionError("frames " + (i - 1) + "-" + i + " sent in a burst");
        if (leading.sentAt.get(400) != 100_000_000L + 400 * TransmitAudio.LEAD_FRAME_SPACING_NANOS)
            throw new AssertionError("lead did not build at twice real time: " + leading.sentAt.get(400));
        if (freezeClock.now() != 100_000_000L + 10_000_000_000L + TransmitAudio.DRAIN_NANOS)
            throw new AssertionError("unkeyed before the held audio played: " + freezeClock.now());
        TestClock stagedClock = new TestClock();
        TestSink staged = new TestSink();
        staged.clock = stagedClock;
        staged.lead = 2000;
        staged.prefix = 48;
        float[] waveform = new float[50 * 480];
        waveform[48 * 480] = -1;
        TransmitAudio.send(waveform, 1, 100, staged, stagedClock);
        if (!staged.events.toString().equals("[key, go@100000000, audio, audio, off]"))
            throw new AssertionError(staged.events);
        if (staged.frames.get(0)[1] != -128 || stagedClock.time != 850_000_000L)
            throw new AssertionError("prefix duplicated or drain shifted");
        TestSink retry = new TestSink();
        TransmitAudio.send(samples, 1, 0, retry, new TestClock());
        if (!retry.events.toString().equals("[key, audio, audio, off]")) throw new AssertionError(retry.events);
    }
}
