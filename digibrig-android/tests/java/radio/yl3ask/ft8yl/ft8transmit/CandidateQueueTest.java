package radio.yl3ask.ft8yl.ft8transmit;

public final class CandidateQueueTest {
    private static CandidateQueue.Caller caller(String station, int order, long heard) {
        return new CandidateQueue.Caller(station, order, 1500, 0, -10, "", "YL3ASK " + station, heard);
    }

    public static void main(String[] args) {
        CandidateQueue queue = new CandidateQueue();
        queue.offer(caller("R2ZDO", 1, 0));
        queue.offer(caller("r2zdo", 2, 0));
        queue.offer(caller("OTHER", 1, 0));
        if (queue.size() != 2) throw new AssertionError("duplicate caller");
        queue.remove("R2ZDO");
        queue.remove(null);
        if (queue.size() != 1 || !"OTHER".equals(queue.poll().station))
            throw new AssertionError("wrong caller removed");

        queue.offer(caller("MM5DIT", 1, 0));
        queue.dropMovedOn("MM5DIT", "YL3ASK", true);
        queue.dropMovedOn("MM5DIT", "<...>", false);
        if (queue.size() != 1) throw new AssertionError("dropped a possible caller");
        queue.dropMovedOn("MM5DIT", "G1PET", false);
        queue.offer(caller("EA7H", 1, 0));
        queue.dropMovedOn("EA7H", "", false);
        if (queue.size() != 0) throw new AssertionError("station that moved on stayed queued");

        queue.offer(caller("OLD", 3, 0));
        queue.offer(caller("RECENT", 1, 1000));
        queue.offer(caller("BEST", 3, 0));
        queue.offer(caller("BEST", 1, 1000));
        queue.dropExpired(CandidateQueue.MAX_AGE_MS);
        if (queue.size() != 3) throw new AssertionError("expired at the boundary");
        queue.dropExpired(CandidateQueue.MAX_AGE_MS + 1);
        CandidateQueue.Caller best = queue.poll();
        if (!"BEST".equals(best.station) || best.order != 3 || !"RECENT".equals(queue.poll().station)
                || queue.poll() != null) throw new AssertionError("expiry or refresh changed priority");

        // The longest waiter goes first, even if a later one is further along or it called again since.
        queue.offer(caller("FIRST", 1, 0));
        queue.offer(caller("LATER", 3, 1000));
        queue.offer(caller("FIRST", 1, 2000));
        if (!"FIRST".equals(queue.poll().station) || !"LATER".equals(queue.poll().station))
            throw new AssertionError("longest waiter is not first");

        for (int i = 0; i < 200; i++) queue.offer(caller("S" + i, 1, 0));
        queue.offer(caller("S199", 2, 1));
        if (queue.size() != 200) throw new AssertionError("refresh evicted a waiting caller");
        queue.offer(caller("NEW", 2, 1));
        if (queue.size() != 200 || !"S199".equals(queue.poll().station)
                || !"S198".equals(queue.poll().station)) throw new AssertionError("capacity or tie break");
        queue.remove("S0");
        if (queue.size() != 198) throw new AssertionError("oldest caller survived overflow");
    }
}
