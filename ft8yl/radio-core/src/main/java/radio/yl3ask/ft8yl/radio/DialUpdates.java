package radio.yl3ask.ft8yl.radio;

import java.util.function.Predicate;

/** Coalesces scrubbing updates while a single CAT command is scheduled or running. */
public final class DialUpdates<T> {
    private static final long INTERVAL_MS = 100;
    private T pending;
    // A worker taking a target must not change the starting point of the next drag.
    private T preview;
    private long previewTime;
    private boolean scheduled;
    private long nextWrite;

    /** Returns the delay for a new worker, or -1 if a worker owns the queue. */
    public long offer(T value, long now) { return offer(value, now, false); }

    public synchronized long offer(T value, long now, boolean interactive) {
        pending = value;
        if (interactive) {
            preview = value;
            previewTime = now;
        }
        if (scheduled) return -1;
        scheduled = true;
        return Math.max(0, nextWrite - now);
    }

    public synchronized T take(long now) {
        nextWrite = now + INTERVAL_MS;
        return takePending();
    }

    /** Pick up a newer target that can reuse the route check already in progress. */
    public synchronized T takeMatching(Predicate<T> matches) {
        return pending != null && matches.test(pending) ? takePending() : null;
    }

    private T takePending() {
        T value = pending;
        pending = null;
        return value;
    }

    public synchronized boolean hasPending() { return pending != null; }

    public synchronized boolean hasWork() { return scheduled; }

    public synchronized T preview() { return preview; }
    public synchronized long previewTime() { return previewTime; }
    public synchronized void clearPreview() { preview = null; }
    public synchronized void discard() { pending = preview = null; }

    /** Releases the worker when no newer value arrived. */
    public synchronized long complete(long now) {
        if (pending == null) {
            scheduled = false;
            return -1;
        }
        return Math.max(0, nextWrite - now);
    }
}
