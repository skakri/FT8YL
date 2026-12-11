package radio.yl3ask.ft8yl.wave;

public class AudioHistoryTest {
    private static final int RATE = 12_000;
    private static final int CHUNK = 120; // 10 ms

    private static float[] chunk(long first) {
        float[] data = new float[CHUNK];
        for (int i = 0; i < CHUNK; i++) data[i] = first + i;
        return data;
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // Steady stream with jitter: chunks arrive 50-90 ms after capture, 70 ms on average.
        AudioHistory history = new AudioHistory(RATE, 6);
        long t = 1_000;
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < 1_000; i++, t += 10)
            history.append(chunk(history.total()), CHUNK, t + 50 + random.nextInt(41));
        // An on-time capture starts at the usual delay, not the fastest arrival seen.
        long usual = history.indexAt(t + 70);
        check(Math.abs(usual - history.total()) <= CHUNK, "steady mapping off by " + (usual - history.total()));

        // A 1.5 s freeze, then the source catches up: the clock must not move.
        long before = history.indexAt(t + 70);
        t += 1_500;
        for (int i = 0; i < 151 + 20; i++)
            history.append(chunk(history.total()), CHUNK, t + 70 + (i < 151 ? 0 : (i - 150) * 10));
        long after = history.indexAt(t + 70 - 1_500);
        check(Math.abs(after - before) <= CHUNK, "freeze moved the clock: " + before + " -> " + after);

        // A late capture reads the slot from its start.
        long start = history.indexAt(t + 70 - 1_500);
        float[] late = history.since(start);
        check(late.length > 0 && late[0] == start, "late capture misaligned");

        // The network path gets 400 ms slower for good: the clock follows after RESETTLE_MS.
        AudioHistory slower = new AudioHistory(RATE, 6);
        long s = 0;
        for (int i = 0; i < 300; i++, s += 10) slower.append(chunk(slower.total()), CHUNK, s + 50);
        s += 400; // a 400 ms hold-up, never caught up
        for (int i = 0; i < 400; i++, s += 10) slower.append(chunk(slower.total()), CHUNK, s + 50);
        check(Math.abs(slower.indexAt(s - 10 + 50) - slower.total()) <= CHUNK, "clock did not follow a lasting delay");

        // Lost input (a reconnect gap without catch-up) is followed the same way.
        AudioHistory gap = new AudioHistory(RATE, 6);
        long g = 0;
        for (int i = 0; i < 100; i++, g += 10) gap.append(chunk(gap.total()), CHUNK, g);
        g += 5_000;
        for (int i = 0; i < 400; i++, g += 10) gap.append(chunk(gap.total()), CHUNK, g);
        check(Math.abs(gap.indexAt(g - 10) - gap.total()) <= CHUNK, "clock did not follow a real gap");

        // Requests older than the stored history are clamped to what is kept.
        check(gap.indexAt(-100_000) == Math.max(0, gap.total() - 6 * RATE), "history clamp");
        check(history.indexAt(-100_000) == history.total() - 6 * RATE, "full history clamp");
        check(new AudioHistory(RATE, 6).indexAt(123) == 0, "empty history");
    }
}
