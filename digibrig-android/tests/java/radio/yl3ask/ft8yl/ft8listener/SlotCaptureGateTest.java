package radio.yl3ask.ft8yl.ft8listener;

public final class SlotCaptureGateTest {
    public static void main(String[] args) throws InterruptedException {
        for (long slot : new long[]{7500, 15000}) {
            SlotCaptureGate gate = new SlotCaptureGate();
            gate.reset(1);
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicInteger claims = new java.util.concurrent.atomic.AtomicInteger();
            Runnable capture = () -> {
                try { start.await(); } catch (InterruptedException error) { throw new RuntimeException(error); }
                if (gate.claim(1, slot * 10 + 3, slot)) claims.incrementAndGet();
            };
            Thread a = new Thread(capture), b = new Thread(capture);
            a.start(); b.start(); start.countDown(); a.join(); b.join();
            if (claims.get() != 1) throw new AssertionError("first slot captured " + claims.get() + " times");
            if (!gate.claim(1, slot * 11, slot) || gate.claim(1, slot * 10, slot))
                throw new AssertionError("slot ordering");
            gate.reset(2);
            if (gate.claim(1, slot * 12, slot) || !gate.claim(2, slot * 12, slot))
                throw new AssertionError("generation cancellation");
        }
        System.out.println("First capture, duplicate tick and restart checks passed");
    }
}
