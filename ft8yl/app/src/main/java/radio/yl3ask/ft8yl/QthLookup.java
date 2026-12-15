package radio.yl3ask.ft8yl;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Serial location enrichment for one session. Clear and close run on the UI thread. */
final class QthLookup implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            task -> new Thread(task, "ft8yl-qth"));
    private final int limit;
    private final Consumer<ArrayList<Ft8Message>> lookup;
    private final Executor ui;
    private final Runnable refresh;
    private volatile long generation;
    private ArrayList<Ft8Message> pending;

    QthLookup(int limit, Consumer<ArrayList<Ft8Message>> lookup, Executor ui, Runnable refresh) {
        this.limit = limit;
        this.lookup = lookup;
        this.ui = ui;
        this.refresh = refresh;
    }

    long generation() { return generation; }

    synchronized void submit(long ticket, List<Ft8Message> rows) {
        if (ticket != generation || worker.isShutdown() || rows.isEmpty()) return;
        // Only one drain can wait behind the active lookup. Keep the newest history window.
        if (pending == null) {
            pending = new ArrayList<>();
            worker.execute(this::drain);
        }
        pending.addAll(rows);
        if (pending.size() > limit) pending.subList(0, pending.size() - limit).clear();
    }

    private void drain() {
        ArrayList<Ft8Message> batch;
        long ticket;
        synchronized (this) {
            batch = pending;
            pending = null;
            ticket = generation;
        }
        if (batch.isEmpty()) return;
        lookup.accept(batch);
        if (ticket == generation) ui.execute(() -> {
            if (ticket == generation) refresh.run();
        });
    }

    synchronized void clear() {
        generation++;
        if (pending != null) pending.clear();
    }

    @Override public synchronized void close() {
        clear();
        worker.shutdownNow();
    }
}
