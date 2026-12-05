package radio.yl3ask.ft8yl.ft8listener;

/** Allows at most one capture per UTC slot in the active listener generation. */
final class SlotCaptureGate {
    private long generation = Long.MIN_VALUE;
    private long lastSlot = Long.MIN_VALUE;

    synchronized void reset(long nextGeneration) {
        generation = nextGeneration;
        lastSlot = Long.MIN_VALUE;
    }

    synchronized boolean claim(long expectedGeneration, long utcMillis, long slotMillis) {
        if (expectedGeneration != generation || slotMillis <= 0) return false;
        long slot = Math.floorDiv(utcMillis, slotMillis);
        if (slot <= lastSlot) return false;
        lastSlot = slot;
        return true;
    }
}
