package radio.yl3ask.ft8yl;

/** Main-thread policy. All timestamps are elapsed realtime, including sleep. */
final class ListeningTimeout {
    enum State { NONE, ASK, LOW, STOP }
    private static final long MINUTE = 60_000L;
    private long idleSince = -1, warnedAt = -1;
    private boolean overnight;
    private State state = State.NONE;

    State tick(long now, boolean unattended, boolean low) {
        if (!unattended) {
            idleSince = warnedAt = -1;
            return state = State.NONE;
        }
        if (idleSince < 0) idleSince = now;
        State next = low ? State.LOW
                : !overnight && now - idleSince >= 30 * MINUTE ? State.ASK : State.NONE;
        if (next != state) warnedAt = now;
        if (next != State.NONE && now - warnedAt >= 5 * MINUTE) return State.STOP;
        return state = next;
    }

    boolean overnight() { return overnight; }

    void setOvernight(boolean enabled) {
        if (overnight == enabled) return;
        overnight = enabled;
        idleSince = -1;
        if (state == State.ASK) state = State.NONE;
    }

    boolean respond(boolean keepOvernight) {
        if (state != State.ASK) return false;
        overnight = keepOvernight;
        idleSince = warnedAt = -1;
        state = State.NONE;
        return true;
    }
}
