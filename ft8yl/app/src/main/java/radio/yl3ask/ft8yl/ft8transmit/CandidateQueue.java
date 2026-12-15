package radio.yl3ask.ft8yl.ft8transmit;

import java.util.ArrayList;
import java.util.List;

/** Waiting callers, accessed only under the owning transmitter's QSO lock. */
final class CandidateQueue {
    static final long MAX_AGE_MS = 2 * 60_000L;
    private static final int CAPACITY = 200;
    private final List<Caller> callers = new ArrayList<>();

    static final class Caller {
        final String station, extraInfo, text;
        final int order, sequence, snr;
        final float frequency;
        private long heard;

        Caller(String station, int order, float frequency, int sequence, int snr,
               String extraInfo, String text, long heard) {
            this.station = station;
            this.order = order;
            this.frequency = frequency;
            this.sequence = sequence;
            this.snr = snr;
            this.extraInfo = extraInfo;
            this.text = text;
            this.heard = heard;
        }
    }

    void offer(Caller next) {
        if (next.station == null || next.station.trim().isEmpty() || "...".equals(next.station)
                || next.order >= 4 || next.text.trim().matches("(?i)^CQ(?:\\s.*)?$")) return;
        for (int i = 0; i < callers.size(); i++) {
            Caller old = callers.get(i);
            if (!old.station.equalsIgnoreCase(next.station)) continue;
            if (next.order > old.order) callers.set(i, next);
            else old.heard = next.heard;
            return;
        }
        if (callers.size() == CAPACITY) callers.remove(0);
        callers.add(next);
    }

    /** Highest exchange step first, last inserted wins ties (decode walks the slot backwards). */
    Caller poll() {
        if (callers.isEmpty()) return null;
        int best = 0;
        for (int i = 1; i < callers.size(); i++) {
            if (callers.get(i).order >= callers.get(best).order) best = i;
        }
        return callers.remove(best);
    }

    int size() { return callers.size(); }

    List<String> messages() {
        List<String> result = new ArrayList<>(size());
        for (Caller caller : callers) result.add(caller.text);
        return result;
    }

    void remove(String station) {
        if (station != null) callers.removeIf(c -> c.station.equalsIgnoreCase(station.trim()));
    }

    /** CQ or working someone else means they moved on. A hashed address could still be us. */
    void dropMovedOn(String from, String to, boolean addressedToUs) {
        if (to != null && !to.contains("...") && !addressedToUs) remove(from);
    }

    void dropExpired(long now) {
        callers.removeIf(c -> now - c.heard > MAX_AGE_MS);
    }
}
