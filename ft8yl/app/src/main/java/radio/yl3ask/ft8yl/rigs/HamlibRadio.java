package radio.yl3ask.ft8yl.rigs;

import android.util.Log;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;

/** One frequency worker per CAT route. Polls use the same backend lock as panel and TX operations. */
abstract class HamlibRadio extends BaseRig {
    final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();

    @Override public final boolean usesHamlib() { return true; }
    @Override public abstract HamlibRig hamlib() throws IOException;
    @Override public final void onReceiveData(byte[] data) { /* Hamlib owns the CAT stream. */ }

    final void startPolling() {
        worker.scheduleWithFixedDelay(this::poll, 2, 2, TimeUnit.SECONDS);
    }

    @Override public final void readFreqFromRig() {
        try { worker.execute(this::poll); }
        catch (RejectedExecutionException closed) { /* Disconnect won the race. */ }
    }

    boolean canPoll() {
        return !worker.isShutdown() && isConnected() && !isPttOn() && catSettled();
    }

    private void poll() {
        try {
            if (!canPoll()) return;
            HamlibRig backend = hamlib();
            synchronized (backend) {
                if (!canPoll() || backend != hamlib()) return;
                long hz = backend.getFrequency();
                if (hz > 0 && hz != getFreq() && canPoll() && backend == hamlib()) setFreq(hz);
            }
        } catch (IOException | RuntimeException error) {
            if (!worker.isShutdown()) Log.w("HamlibRadio", "CAT polling failed", error);
        }
    }
}
