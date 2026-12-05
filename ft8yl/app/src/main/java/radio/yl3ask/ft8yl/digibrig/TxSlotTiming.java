package radio.yl3ask.ft8yl.digibrig;

/** Computes the remaining wait before PTT so audio starts at the configured slot offset. */
public final class TxSlotTiming {
    private TxSlotTiming() { }

    public static long waitBeforeKey(long utcMillis, long slotMillis, int audioOffsetMillis, int pttDelayMillis) {
        if (slotMillis <= 0 || pttDelayMillis < 0) throw new IllegalArgumentException("Invalid transmit timing");
        long offset = Math.floorMod(utcMillis, slotMillis);
        // UtcTimer considers the next sequence active up to 50 ms before its boundary.
        if (offset >= slotMillis - 50) offset -= slotMillis;
        long keyOffset = Math.max(0L, (long) audioOffsetMillis - pttDelayMillis);
        return Math.max(0L, keyOffset - offset);
    }
}
