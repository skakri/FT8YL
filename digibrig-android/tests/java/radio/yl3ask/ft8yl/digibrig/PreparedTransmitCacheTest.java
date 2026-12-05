package radio.yl3ask.ft8yl.digibrig;

/** Exercises preparation identity, freshness and cancellation without radio I/O. */
public final class PreparedTransmitCacheTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void publish(PreparedTransmitCache cache, long generation, long session,
                                Object owner, long receiveHz, int audioHz, long txHz,
                                boolean split, long time) {
        check(cache.publish(generation, session, owner, receiveHz, audioHz, txHz, split, time),
              "could not publish prepared state");
    }

    public static void main(String[] args) throws Exception {
        final long rx = 7_074_000, tx = 7_073_500;
        Object ownerA = new Object();
        Object ownerB = new Object();
        PreparedTransmitCache cache = new PreparedTransmitCache();
        long generation = cache.generation();
        publish(cache, generation, 1, ownerA, rx, 1000, tx, true, 100);
        PreparedTransmitCache.Entry entry = cache.reuse(1, ownerA, rx, 1000, 101);
        check(entry != null && entry.txHz == tx && entry.split, "same session cannot reuse preparation");
        check(cache.reuse(1, ownerA, rx, 1001, 101) == null, "different audio frequency reused preparation");
        check(cache.reuse(1, ownerA, rx + 1, 1000, 101) == null, "different receive dial reused preparation");
        check(cache.reuse(2, ownerA, rx, 1000, 101) == null, "different session reused preparation");
        check(cache.reuse(1, ownerB, rx, 1000, 101) == null, "different owner reused preparation");
        entry = cache.take(1, ownerA, rx, tx, 102);
        check(entry != null && entry.session == 1 && entry.owner == ownerA && entry.audioHz == 1000,
              "valid preparation could not be consumed");
        check(cache.take(1, ownerA, rx, tx, 103) == null, "preparation consumed twice");
        check(cache.reuse(1, ownerA, rx, 1000, 103) == null, "consumed preparation was reusable");

        generation = cache.generation();
        publish(cache, generation, 1, ownerA, rx, 1000, tx, true, 200);
        check(cache.reuse(1, ownerA, rx, 1000, 30_200) != null, "TTL expired at its inclusive boundary");
        check(cache.reuse(1, ownerA, rx, 1000, 30_201) == null, "expired preparation was reused");
        check(cache.take(1, ownerA, rx, tx, 30_201) == null, "expired preparation was consumed");

        generation = cache.generation();
        publish(cache, generation, 1, ownerA, rx, 1000, tx, true, 250);
        check(cache.take(1, ownerA, rx, tx, 249) == null, "clock regression accepted stale preparation");

        generation = cache.generation();
        cache.invalidate();
        check(!cache.isCurrent(generation), "invalidated generation is current");
        check(!cache.publish(generation, 1, ownerA, rx, 1000, tx, true, 300),
              "in-flight preparation was published after invalidation");
        check(cache.take(1, ownerA, rx, tx, 301) == null, "invalidated preparation was consumed");

        generation = cache.generation();
        publish(cache, generation, 1, ownerA, rx, 1000, tx, true, 400);
        check(cache.take(2, ownerA, rx, tx, 401) == null, "old preparation crossed a reconnect");
        generation = cache.generation();
        publish(cache, generation, 2, ownerB, rx, 1000, tx, true, 402);
        check(cache.take(2, ownerB, rx, tx + 1, 403) == null, "changed transmit dial accepted");
        generation = cache.generation();
        publish(cache, generation, 2, ownerB, rx, 1000, tx, true, 404);
        check(cache.take(2, ownerB, rx + 1, tx, 405) == null, "changed receive dial accepted");
        check(cache.take(2, ownerB, rx, tx, 406) == null, "mismatched take did not invalidate preparation");

        generation = cache.generation();
        publish(cache, generation, 2, ownerB, rx, 1000, tx, true, 500);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger successes = new java.util.concurrent.atomic.AtomicInteger();
        Runnable consume = () -> {
            try {
                start.await();
                if (cache.take(2, ownerB, rx, tx, 501) != null) successes.incrementAndGet();
            } catch (InterruptedException error) { throw new AssertionError(error); }
        };
        Thread first = new Thread(consume), second = new Thread(consume);
        first.start(); second.start(); start.countDown(); first.join(); second.join();
        check(successes.get() == 1, "concurrent attempts consumed preparation more than once");
    }
}
