package radio.yl3ask.ft8yl.ft8transmit;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class PreparedWaveformsTest {
    public static void main(String[] args) throws Exception {
        PreparedWaveforms cache = new PreparedWaveforms();
        CountDownLatch oldStarted = new CountDownLatch(1);
        CountDownLatch unblockOld = new CountDownLatch(1);
        CountDownLatch newDone = new CountDownLatch(2);
        cache.prepare("old", 1300, false, (tone, ft4) -> {
            oldStarted.countDown();
            try { unblockOld.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
            return new float[]{tone};
        });
        if (!oldStarted.await(2, TimeUnit.SECONDS)) throw new AssertionError("old not started");
        cache.prepare("new", 2300, true, (tone, ft4) -> {
            if (!ft4) throw new AssertionError("mode");
            newDone.countDown();
            return new float[]{tone};
        });
        if (cache.get("old", 1300) != null || cache.get("new", 2300) != null)
            throw new AssertionError("unprepared data available");
        unblockOld.countDown();
        if (!newDone.await(2, TimeUnit.SECONDS)) throw new AssertionError("preparation timed out");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (cache.get("new", 1800) == null && System.nanoTime() < deadline) Thread.yield();
        if (cache.get("new", 2300)[0] != 2300 || cache.get("new", 1800)[0] != 1800)
            throw new AssertionError("wrong waveform");
        if (cache.get("old", 1300) != null || cache.get("new", 1500) != null)
            throw new AssertionError("stale or wrong tone accepted");

        cache.prepare("failed", 1900, false, (tone, ft4) -> {
            throw new IllegalArgumentException("Invalid message");
        });
        awaitFailure(cache, "failed", 1900);
        cache.prepare("recovered", 1900, false, (tone, ft4) -> new float[]{tone});
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (cache.get("recovered", 1900) == null && System.nanoTime() < deadline) Thread.yield();
        if (cache.get("recovered", 1900) == null) throw new AssertionError("new request did not recover");
        System.out.println("Waveform preparation and invalidation passed");
        System.exit(0);
    }

    private static void awaitFailure(PreparedWaveforms cache, String key, float tone) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            try {
                if (cache.get(key, tone) != null) throw new AssertionError("failed waveform was published");
            } catch (IllegalStateException error) {
                if (!(error.getCause() instanceof IllegalArgumentException)) throw error;
                return;
            }
            Thread.yield();
        }
        throw new AssertionError("encoder failure was not reported");
    }
}
