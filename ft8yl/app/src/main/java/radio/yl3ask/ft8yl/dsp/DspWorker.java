package radio.yl3ask.ft8yl.dsp;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.ArrayList;

/** Serial decoder owner with one pending slot and generation-based cancellation. */
public final class DspWorker implements AutoCloseable {
    public interface Job { void run(long generation); }
    private final AtomicLong generation = new AtomicLong();
    private int outstanding;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "ft8yl-dsp");
                thread.setDaemon(true);
                return thread;
            });

    /** FT8/FT4 may replace a waiting job; optional work is admitted only when idle. */
    public synchronized boolean submit(Job job, boolean replacePending) {
        if (job == null || executor.isShutdown()) return false;
        if (!replacePending && outstanding != 0) return false;
        final long ticket = generation.get();
        Runnable task = () -> {
            try { if (isCurrent(ticket)) job.run(ticket); }
            finally { finished(); }
        };
        try {
            outstanding++;
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException full) {
            outstanding--;
            if (!replacePending || executor.isShutdown()) return false;
            if (executor.getQueue().poll() != null) outstanding--;
            try { outstanding++; executor.execute(task); return true; }
            catch (RejectedExecutionException closed) { outstanding--; return false; }
        }
    }

    private synchronized void finished() { outstanding--; }
    public long generation() { return generation.get(); }
    public boolean isCurrent(long ticket) { return generation.get() == ticket && !executor.isShutdown(); }
    public synchronized void invalidate() {
        generation.incrementAndGet();
        ArrayList<Runnable> removed = new ArrayList<>();
        executor.getQueue().drainTo(removed);
        outstanding -= removed.size();
    }
    @Override public synchronized void close() {
        generation.incrementAndGet();
        outstanding -= executor.shutdownNow().size();
    }
}
