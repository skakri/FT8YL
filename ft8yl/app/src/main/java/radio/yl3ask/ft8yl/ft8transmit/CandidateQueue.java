package radio.yl3ask.ft8yl.ft8transmit;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Upkeep of the list of stations that called us and wait for an answer. */
public final class CandidateQueue {
    /** A caller not heard calling us again for this long has given up. */
    public static final long MAX_AGE_MS = 2 * 60_000L;

    private CandidateQueue() { }

    public static void removeCallsign(List<Map<String, Object>> callers, String callsign) {
        if (callsign == null || callsign.trim().isEmpty()) return;
        String target = callsign.trim();
        callers.removeIf(candidate -> matches(candidate, target));
    }

    /**
     * A queued caller heard calling CQ or working another station has moved on; answering them
     * later only interrupts their next QSO. {@code to} is empty for a CQ; a hashed callsign
     * ({@code <...>}) could be us, so it does not count.
     */
    public static void dropMovedOn(List<Map<String, Object>> callers, String from, String to,
                                   Predicate<String> isMine) {
        if (from == null || to == null || to.contains("...") || isMine.test(to)) return;
        removeCallsign(callers, from);
    }

    /** Drops callers last heard calling us before {@code nowMs - MAX_AGE_MS}. */
    public static void dropExpired(List<Map<String, Object>> callers, long nowMs) {
        callers.removeIf(candidate -> candidate != null
                && candidate.get("heard") instanceof Long
                && nowMs - (Long) candidate.get("heard") > MAX_AGE_MS);
    }

    private static boolean matches(Map<String, Object> candidate, String target) {
        if (candidate == null) return false;
        Object value = candidate.get("callSign");
        return value instanceof String && target.equalsIgnoreCase(((String) value).trim());
    }
}
