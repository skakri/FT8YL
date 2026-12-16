package radio.yl3ask.ft8yl.radio;

import java.io.IOException;
import java.util.function.Predicate;

/**
 * Rules for tuning a radio by dragging the spectrum: requests are coalesced through
 * {@link DialUpdates}, the gesture shows a preview, and the dial settles once the radio confirms
 * it. Only a dial the radio confirmed is saved. All I/O and timing go through {@link Port}.
 */
public final class SpectrumDialController<T> {
    /** How long a network radio may take to report the frequency it was sent. */
    public static final long NETWORK_CONFIRMATION_MS = 1500;
    static final long SETTLE_MS = 250;

    public interface Port<T> {
        long now();
        /** Run on the CAT worker after the delay; false if the worker has shut down. */
        boolean scheduleWork(Runnable task, long delayMs);
        /** Run on the main thread after the delay, replacing an earlier settle. */
        void scheduleSettle(Runnable task, long delayMs);
        void cancelSettle(Runnable task);
        /** Write the request to the radio. */
        void apply(T request) throws IOException;
        /** Whether a network radio has yet to report the frequency in this preview. */
        boolean awaitingReport(T preview);
        /** Show the gesture's preview; null clears it. */
        void showPreview(T request);
        /** The last write failed and nothing newer is queued. */
        void failed(String message);
        /** Save a dial the radio confirmed; announce it when tuning settled on its own. */
        void settled(long hz, boolean announce);
    }

    private final Port<T> port;
    private final DialUpdates<T> updates = new DialUpdates<>();
    private final Runnable settleTask = this::settle;
    private final Runnable drainTask = this::drain;
    private boolean gesture, tuning;
    private long settledHz;

    public SpectrumDialController(Port<T> port) { this.port = port; }

    public synchronized void beginGesture() {
        gesture = true;
        port.cancelSettle(settleTask);
    }

    public synchronized void endGesture() {
        gesture = false;
        port.scheduleSettle(settleTask, SETTLE_MS);
    }

    /** Queue a dial change; one from the UI during a gesture also becomes the preview. */
    public synchronized void request(T request, boolean fromUi) {
        boolean interactive = gesture && fromUi;
        long delay = updates.offer(request, port.now(), interactive);
        if (interactive) {
            tuning = true;
            port.showPreview(request);
        }
        schedule(delay);
    }

    /**
     * A dial the radio confirmed, or one chosen offline. Returns true while a gesture owns
     * tuning: the dial is then saved when tuning settles, so the caller must not save it.
     */
    public synchronized boolean confirmed(long hz, boolean fromRadio) {
        if (fromRadio && (gesture || tuning)) {
            tuning = true;
            settledHz = hz;
            if (!gesture) port.scheduleSettle(settleTask, SETTLE_MS);
            return true;
        }
        settledHz = 0;
        return false;
    }

    /** The connection ended: drop queued writes and keep a dial the radio already confirmed. */
    public synchronized void reset() {
        port.cancelSettle(settleTask);
        updates.discard();
        if (settledHz > 0) port.settled(settledHz, false);
        settledHz = 0;
        gesture = tuning = false;
        port.showPreview(null);
    }

    public T preview() { return updates.preview(); }

    /** A newer request that can reuse the route check already done for this one. */
    public T takeMatching(Predicate<T> matches) { return updates.takeMatching(matches); }

    public boolean hasWork() { return updates.hasWork(); }

    private void schedule(long delay) {
        if (delay >= 0 && !port.scheduleWork(drainTask, delay)) updates.discard();
    }

    private void drain() {
        T request = updates.take(port.now());
        try {
            if (request != null) port.apply(request);
        } catch (IOException | RuntimeException error) {
            boolean report;
            synchronized (this) {
                report = !updates.hasPending();
                if (report) updates.clearPreview();
            }
            if (report) port.failed(error.getMessage());
        } finally {
            synchronized (this) {
                long delay = updates.complete(port.now());
                if (delay >= 0) schedule(delay);
                else if (!gesture) port.scheduleSettle(settleTask, SETTLE_MS);
            }
        }
    }

    private synchronized void settle() {
        if (gesture || updates.hasWork() || !tuning) return;
        T preview = updates.preview();
        if (preview != null && port.awaitingReport(preview)
                && port.now() - updates.previewTime() < NETWORK_CONFIRMATION_MS) {
            port.scheduleSettle(settleTask, SETTLE_MS);
            return;
        }
        tuning = false;
        updates.clearPreview();
        port.showPreview(null);
        if (settledHz > 0) port.settled(settledHz, true);
        settledHz = 0;
    }
}
