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
        System.out.println("Selected and completed candidate cleanup passed");
    }
}
