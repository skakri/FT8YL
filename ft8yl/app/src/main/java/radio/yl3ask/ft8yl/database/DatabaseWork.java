package radio.yl3ask.ft8yl.database;

import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

import radio.yl3ask.ft8yl.ui.ToastMessage;

/** FIFO for process-owned database work. Never run a rejected operation on the caller. */
public final class DatabaseWork {
    public static final DatabaseWork ORDERED = new DatabaseWork("ft8yl-database", 1024);
    // Row lookups are disposable. Keep them out of the config/log queue and the session's QTH batch.
    public static final DatabaseWork LOOKUPS = new DatabaseWork("ft8yl-lookup", 128);

    private final ThreadPoolExecutor worker;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    DatabaseWork(String name, int capacity) {
        worker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(capacity), task -> new Thread(task, name));
        worker.allowCoreThreadTimeOut(true);
    }

    boolean hasLookupBacklog() {
        return worker.getQueue().size() >= 128;
    }

    /** Writes and startup actions finish on the worker, even after the requesting view closes. */
    public void execute(Runnable action) {
        execute(action, DatabaseWork::report);
    }

    public void execute(Runnable action, Consumer<RuntimeException> failure) {
        try {
            worker.execute(() -> {
                try {
                    action.run();
                } catch (RuntimeException error) {
                    MAIN.post(() -> failure.accept(error));
                }
            });
        } catch (RejectedExecutionException full) {
            MAIN.post(() -> failure.accept(full));
        }
    }

    public static void report(RuntimeException error) {
        Log.e("DatabaseWork", "Database operation failed", error);
        ToastMessage.show("Database operation failed: " + error.getClass().getSimpleName());
    }

    /** Results and failures run on main. Cancel on main to retire even an already posted result. */
    public <T> Request query(Function<CancellationSignal, T> read, Consumer<T> success,
                             Consumer<RuntimeException> failure) {
        Request request = new Request();
        request.task = () -> {
            if (request.signal.isCanceled()) return;
            try {
                T value = read.apply(request.signal);
                request.deliver(() -> success.accept(value));
            } catch (RuntimeException error) {
                request.deliver(() -> failure.accept(error));
            }
        };
        try {
            worker.execute(request.task);
        } catch (RejectedExecutionException full) {
            request.deliver(() -> failure.accept(full));
        }
        return request;
    }

    public final class Request {
        private final CancellationSignal signal = new CancellationSignal();
        private Runnable task;

        private Request() {}

        public void cancel() {
            signal.cancel();
            worker.remove(task);
        }

        private void deliver(Runnable callback) {
            MAIN.post(() -> {
                if (!signal.isCanceled()) callback.run();
            });
        }
    }
}
