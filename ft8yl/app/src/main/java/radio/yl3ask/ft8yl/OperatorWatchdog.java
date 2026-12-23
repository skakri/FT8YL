package radio.yl3ask.ft8yl;

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * Operator supervision of one radio session: transmitting is authorized for a limited time after the
 * operator last did something deliberate, and only the operator can extend it. It says whether we may
 * transmit; the transmitter stops itself.
 *
 * <p>Once the time is up the authorization is gone, whoever notices first: a renewal that comes later
 * fails, and only enabling TX starts a new one. The clock must be monotonic and count device sleep.
 */
public final class OperatorWatchdog {
    private static final int MINUTE = 60_000;
    public static final int DEFAULT_MS = 3 * MINUTE;
    /** A phone locked for longer than this is unattended. */
    static final int LOCK_MS = MINUTE;
    private static final int[] CHOICES_MS = {MINUTE, 2 * MINUTE, DEFAULT_MS, 5 * MINUTE, 10 * MINUTE, 15 * MINUTE};

    private final LongSupplier clock;
    private final IntSupplier limitMs;
    private boolean armed;
    private boolean expired;
    private long renewedAt;
    /** The limit when last renewed: a longer one set since applies from the next renewal. */
    private int grantedMs;
    /** When the phone was locked; -1 while it is not. */
    private long lockedAt = -1;

    public OperatorWatchdog(LongSupplier clock, IntSupplier limitMs) {
        this.clock = clock;
        this.limitMs = limitMs;
    }

    /** The timeouts on offer, shortest first. */
    public static int[] choices() { return CHOICES_MS.clone(); }

    /**
     * A saved timeout as one on offer: the longest that does not exceed it. Off (0, once possible)
     * and nonsense become the default.
     */
    public static int validLimit(long ms) {
        if (ms <= 0) return DEFAULT_MS;
        int valid = CHOICES_MS[0];
        for (int choice : CHOICES_MS) if (choice <= ms) valid = choice;
        return valid;
    }

    /** The operator enabled TX. */
    public synchronized void arm() {
        armed = true;
        expired = false;
        grant();
    }

    /** TX was turned off, for whatever reason. An expiration stays on record until TX is enabled. */
    public synchronized void disarm() { armed = false; }

    /** The operator did something deliberate. False if there is nothing to extend: TX is off or time is up. */
    public synchronized boolean renew() {
        if (!authorized()) return false;
        grant();
        return true;
    }

    private void grant() {
        renewedAt = clock.getAsLong();
        if (lockedAt >= 0) lockedAt = renewedAt;
        grantedMs = validLimit(limitMs.getAsInt());
    }

    public synchronized boolean authorized() {
        if (armed && !expired && clock.getAsLong() >= end()) expired = true;
        return armed && !expired;
    }

    private long end() {
        long end = renewedAt + allowedMs();
        return lockedAt < 0 ? end : Math.min(end, lockedAt + LOCK_MS);
    }

    /** A lock leaves at most {@link #LOCK_MS}; unlocking within it gives back the rest of the time. */
    public synchronized void setLocked(boolean locked) {
        if (locked == isLocked()) return;
        authorized(); // time that ran out while locked stays out
        lockedAt = locked ? clock.getAsLong() : -1;
    }

    public synchronized boolean isLocked() { return lockedAt >= 0; }

    /** True once for each expiration, for the one who then stops the transmitter. */
    public synchronized boolean expire() {
        if (!armed || authorized()) return false;
        armed = false;
        return true;
    }

    /** Time ran out, and the operator has not enabled TX since. */
    public synchronized boolean hasExpired() { return expired; }

    /** A shorter limit applies at once. */
    public synchronized int allowedMs() { return Math.min(grantedMs, validLimit(limitMs.getAsInt())); }

    /** When the authorization ends, on this watchdog's clock; 0 without one. */
    public synchronized long deadline() { return authorized() ? end() : 0; }

    public synchronized long remainingMs() {
        return authorized() ? Math.max(0, end() - clock.getAsLong()) : 0;
    }
}
