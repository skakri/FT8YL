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
        // Steady stream: sample n arrives 50 ms after it was captured at n / RATE seconds.
        AudioHistory history = new AudioHistory(RATE, 6);
        long t = 1_000;
        for (int i = 0; i < 500; i++, t += 10) history.append(chunk(history.total()), CHUNK, t + 50);
        // The clock gives the samples delivered by a moment, so an on-time capture starts where it always did.
        check(history.indexAt(1_000 + 50 + 2_000) == 2 * RATE + CHUNK, "steady mapping " + history.indexAt(3_050));

        // A 1.5 s freeze, then the source catches up: the clock must not move.
        long before = history.indexAt(t + 50);
        t += 1_500;
        for (int i = 0; i < 151 + 20; i++) history.append(chunk(history.total()), CHUNK, t + 50 + (i < 151 ? 0 : (i - 150) * 10));
        long after = history.indexAt(t + 50 - 1_500);
        check(after == before, "freeze moved the clock: " + before + " -> " + after);

        // A late capture reads the slot from its true start.
        long start = history.indexAt(t + 50 - 1_500);
        float[] late = history.since(start);
        check(late.length > 0 && late[0] == start, "late capture misaligned: " + (late.length > 0 ? late[0] : -1) + " vs " + start);

        // Lost input (a reconnect gap without catch-up): the clock follows after RESETTLE_MS.
        AudioHistory gap = new AudioHistory(RATE, 6);
        long g = 0;
        for (int i = 0; i < 100; i++, g += 10) gap.append(chunk(gap.total()), CHUNK, g);
        g += 5_000;
        for (int i = 0; i < 400; i++, g += 10) gap.append(chunk(gap.total()), CHUNK, g);
        long expected = gap.total() - CHUNK; // the newest chunk arrived at g - 10
        check(Math.abs(gap.indexAt(g - 10) - expected) <= CHUNK, "clock did not follow a real gap: " + gap.indexAt(g - 10) + " vs " + expected);

        // Requests older than the stored history are clamped to what is kept.
        check(gap.indexAt(-100_000) == Math.max(0, gap.total() - 6 * RATE), "history clamp");
        check(history.indexAt(-100_000) == history.total() - 6 * RATE, "full history clamp");
        check(new AudioHistory(RATE, 6).indexAt(123) == 0, "empty history");
    }
}
