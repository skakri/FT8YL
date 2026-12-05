package radio.yl3ask.ft8yl.ft8transmit;

import java.util.List;
import java.util.Map;

/** Removes all queued entries for a contact from both candidate lists. */
public final class CandidateQueue {
    private CandidateQueue() { }

    public static void removeCallsign(List<Map<String, Object>> callers,
                                      List<Map<String, Object>> cq, String callsign) {
        if (callsign == null || callsign.trim().isEmpty()) return;
        String target = callsign.trim();
        callers.removeIf(candidate -> matches(candidate, target));
        cq.removeIf(candidate -> matches(candidate, target));
    }

    private static boolean matches(Map<String, Object> candidate, String target) {
        if (candidate == null) return false;
        Object value = candidate.get("callSign");
        return value instanceof String && target.equalsIgnoreCase(((String) value).trim());
    }
}
