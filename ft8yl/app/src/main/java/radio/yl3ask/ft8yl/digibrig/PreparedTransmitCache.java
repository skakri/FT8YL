package radio.yl3ask.ft8yl.digibrig;

/** A short-lived, single-use CAT preparation bound to one authenticated session. */
public final class PreparedTransmitCache {
    private static final long MAX_AGE_MS = 30000;
    public static final class Entry {
        public final long session, receiveHz, txHz, createdAt;
        public final Object owner;
        public final int audioHz;
        public final boolean split;
        Entry(long session, Object owner, long receiveHz, int audioHz,
              long txHz, boolean split, long createdAt) {
            this.session = session; this.owner = owner; this.receiveHz = receiveHz;
            this.audioHz = audioHz; this.txHz = txHz; this.split = split; this.createdAt = createdAt;
        }
        private boolean fresh(long nowMillis) {
            long age = nowMillis - createdAt;
            return age >= 0 && age <= MAX_AGE_MS;
        }
    }
    private long generation;
    private Entry entry;
    public synchronized long generation() { return generation; }
    public synchronized boolean isCurrent(long expected) { return generation == expected; }
    public synchronized void invalidate() { generation++; entry = null; }
    public synchronized Entry reuse(long session, Object owner, long receiveHz, int audioHz, long nowMillis) {
        Entry candidate = entry;
        return candidate != null && candidate.session == session && candidate.owner == owner
                && candidate.receiveHz == receiveHz && candidate.audioHz == audioHz
                && candidate.fresh(nowMillis) ? candidate : null;
    }
    public synchronized boolean publish(long expectedGeneration, long session, Object owner,
                                        long receiveHz, int audioHz, long txHz, boolean split, long nowMillis) {
        if (generation != expectedGeneration || session == 0 || owner == null) return false;
        entry = new Entry(session, owner, receiveHz, audioHz, txHz, split, nowMillis);
        return true;
    }
    /** Consuming a mismatched or expired preparation also clears it. */
    public synchronized Entry take(long session, Object owner, long receiveHz, long txHz, long nowMillis) {
        Entry candidate = entry;
        invalidate();
        return candidate != null && candidate.session == session && candidate.owner == owner
                && candidate.receiveHz == receiveHz && candidate.txHz == txHz
                && candidate.fresh(nowMillis) ? candidate : null;
    }
}
