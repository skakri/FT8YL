package radio.yl3ask.ft8yl.ft8transmit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CandidateQueueTest {
    private static Map<String, Object> candidate(String callsign) {
        Map<String, Object> item = new HashMap<>();
        item.put("callSign", callsign);
        return item;
    }
    public static void main(String[] args) {
        List<Map<String, Object>> callers = new ArrayList<>();
        callers.add(candidate("R2ZDO")); callers.add(candidate("r2zdo")); callers.add(candidate("OTHER"));
        CandidateQueue.removeCallsign(callers, "R2ZDO");
        if (callers.size() != 1 || !"OTHER".equals(callers.get(0).get("callSign")))
            throw new AssertionError("completed or selected target remained queued");
        CandidateQueue.removeCallsign(callers, null);
        if (callers.size() != 1) throw new AssertionError("unrelated caller removed");
        // MM5DIT called us, then was heard working G1PET: no longer waiting for us.
        java.util.function.Predicate<String> mine = "YL3ASK"::equals;
        callers.add(candidate("MM5DIT"));
        CandidateQueue.dropMovedOn(callers, "MM5DIT", "YL3ASK", mine);
        if (callers.size() != 2) throw new AssertionError("a caller still calling us was dropped");
        CandidateQueue.dropMovedOn(callers, "MM5DIT", "<...>", mine);
        if (callers.size() != 2) throw new AssertionError("a hashed callsign, possibly us, dropped the caller");
        CandidateQueue.dropMovedOn(callers, "MM5DIT", "G1PET", mine);
        if (callers.size() != 1) throw new AssertionError("a caller working someone else stayed queued");
        callers.add(candidate("EA7H"));
        CandidateQueue.dropMovedOn(callers, "EA7H", "", mine); // EA7H calls CQ
        if (callers.size() != 1) throw new AssertionError("a caller now calling CQ stayed queued");
        // Callers not heard for two minutes have given up; unknown age is kept.
        Map<String, Object> old = candidate("OLD"); old.put("heard", 0L); callers.add(old);
        Map<String, Object> recent = candidate("RECENT"); recent.put("heard", 100_000L); callers.add(recent);
        CandidateQueue.dropExpired(callers, CandidateQueue.MAX_AGE_MS + 1);
        if (callers.size() != 2 || callers.contains(old)) throw new AssertionError("expiry kept " + callers);
        System.out.println("Selected and completed candidate cleanup passed");
    }
}
