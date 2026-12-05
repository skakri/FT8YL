package radio.yl3ask.ft8yl.dsp;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class DspWorkerTest {
    private static void waitFor(CountDownLatch latch) throws Exception {
        if (!latch.await(2, TimeUnit.SECONDS)) throw new AssertionError("worker timeout");
    }
    public static void main(String[] args) throws Exception {
        DspWorker worker = new DspWorker();
        CountDownLatch running = new CountDownLatch(1), release = new CountDownLatch(1), done = new CountDownLatch(1);
        AtomicInteger sequence = new AtomicInteger();
        worker.submit(ticket -> { running.countDown(); try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }, true);
        waitFor(running);
        if (worker.submit(ticket -> { throw new AssertionError("optional work ran while busy"); }, false)) throw new AssertionError("optional work accepted");
        worker.submit(ticket -> sequence.set(1), true);
        worker.submit(ticket -> { sequence.set(2); done.countDown(); }, true);
        release.countDown(); waitFor(done);
        if (sequence.get() != 2) throw new AssertionError("latest job did not replace pending job");
        CountDownLatch started = new CountDownLatch(1), finish = new CountDownLatch(1), checked = new CountDownLatch(1);
        worker.submit(ticket -> { started.countDown(); try { finish.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } if (worker.isCurrent(ticket)) sequence.set(3); checked.countDown(); }, true);
        waitFor(started); worker.invalidate(); finish.countDown(); waitFor(checked);
        if (sequence.get() != 2) throw new AssertionError("obsolete result was published");
        worker.close();
        if (worker.submit(ticket -> {}, true)) throw new AssertionError("closed worker accepted work");
    }
}
