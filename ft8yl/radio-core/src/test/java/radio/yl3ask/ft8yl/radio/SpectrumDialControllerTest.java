package radio.yl3ask.ft8yl.radio;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Drives SpectrumDialController with a fake clock and hand-run CAT and main-thread queues. */
public final class SpectrumDialControllerTest {
    static final class Req {
        final boolean tx;
        final long hz;
        Req(boolean tx, long hz) { this.tx = tx; this.hz = hz; }
    }

    static final class Port implements SpectrumDialController.Port<Req> {
        long now;
        boolean closed, awaiting;
        IOException failNext;
        final List<Req> applied = new ArrayList<>();
        final List<Req> previews = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final List<long[]> saved = new ArrayList<>(); // {hz, announced}
        private final List<Object[]> tasks = new ArrayList<>(); // {at, runnable}

        @Override public long now() { return now; }
        @Override public boolean scheduleWork(Runnable task, long delayMs) {
            if (closed) return false;
            tasks.add(new Object[]{now + delayMs, task});
            return true;
        }
        @Override public void scheduleSettle(Runnable task, long delayMs) {
            cancelSettle(task);
            tasks.add(new Object[]{now + delayMs, task});
        }
        @Override public void cancelSettle(Runnable task) { tasks.removeIf(t -> t[1] == task); }
        @Override public void apply(Req request) throws IOException {
            IOException failure = failNext;
            failNext = null;
            if (failure != null) throw failure;
            applied.add(request);
        }
        @Override public boolean awaitingReport(Req preview) { return awaiting; }
        @Override public void showPreview(Req request) { previews.add(request); }
        @Override public void failed(String message) { failures.add(message); }
        @Override public void settled(long hz, boolean announce) { saved.add(new long[]{hz, announce ? 1 : 0}); }

        /** Run every task due by now + ms, in time order. */
        void advance(long ms) {
            long end = now + ms;
            while (true) {
                Object[] next = null;
                for (Object[] task : tasks) if ((long) task[0] <= end && (next == null || (long) task[0] < (long) next[0])) next = task;
                if (next == null) break;
                tasks.remove(next);
                now = Math.max(now, (long) next[0]);
                ((Runnable) next[1]).run();
            }
            now = end;
        }
        Req lastPreview() { return previews.isEmpty() ? null : previews.get(previews.size() - 1); }
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) { run(); }

    static void run() {
        rapidRxGestureWritesTheLatestAndSavesTheConfirmedDial();
        txPreviewKeepsItsIdentity();
        writesAreRateLimited();
        lastRadioReportWins();
        unconfirmedDialIsNotSaved();
        networkRadioGetsTimeToReport();
        failedWriteClearsThePreview();
        disconnectKeepsOnlyTheConfirmedDial();
        closedWorkerDropsTheRequest();
        offlineChangesAreTheCallersToSave();
        System.out.println("Spectrum dial controller tests passed");
    }

    private static void rapidRxGestureWritesTheLatestAndSavesTheConfirmedDial() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        Req last = null;
        for (int i = 1; i <= 5; i++) dial.request(last = new Req(false, 7_074_000 + i * 100), true);
        port.advance(0);
        check(port.applied.size() == 1 && port.applied.get(0) == last, "coalesced to one write of the latest");
        check(dial.confirmed(7_074_500, true), "a confirmation during the gesture belongs to it");
        port.advance(1_000);
        check(port.saved.isEmpty(), "saved while the finger was still down");
        dial.endGesture();
        port.advance(249);
        check(port.saved.isEmpty(), "settled early");
        port.advance(1);
        check(port.saved.size() == 1 && port.saved.get(0)[0] == 7_074_500 && port.saved.get(0)[1] == 1,
                "settled dial not saved and announced once");
        check(port.lastPreview() == null && dial.preview() == null, "preview kept after settling");
    }

    private static void txPreviewKeepsItsIdentity() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        Req tx = new Req(true, 7_075_000);
        dial.request(tx, true);
        check(port.lastPreview() == tx && dial.preview() == tx, "TX preview replaced by a copy");
        port.advance(0);
        check(port.applied.get(0) == tx, "TX write lost its request");
    }

    private static void writesAreRateLimited() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        dial.request(new Req(false, 7_074_100), true);
        port.advance(0);
        port.advance(30);
        Req next = new Req(false, 7_074_200);
        dial.request(next, true);
        port.advance(69);
        check(port.applied.size() == 1, "second write within 100 ms");
        port.advance(1);
        check(port.applied.size() == 2 && port.applied.get(1) == next, "second write not sent after the interval");
    }

    private static void lastRadioReportWins() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        dial.request(new Req(false, 7_074_300), true);
        port.advance(0);
        dial.confirmed(7_074_300, true);
        dial.confirmed(7_074_100, true); // a late report of an earlier position arrives last
        dial.endGesture();
        port.advance(250);
        check(port.saved.size() == 1 && port.saved.get(0)[0] == 7_074_100, "did not save the radio's last report");
    }

    private static void unconfirmedDialIsNotSaved() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        dial.request(new Req(false, 7_074_300), true);
        port.advance(0);
        dial.endGesture();
        port.advance(250);
        check(port.saved.isEmpty(), "saved a dial the radio never confirmed");
        check(port.lastPreview() == null, "preview kept after settling");
    }

    private static void networkRadioGetsTimeToReport() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        port.awaiting = true;
        dial.beginGesture();
        dial.request(new Req(false, 7_074_300), true);
        port.advance(0);
        dial.endGesture();
        port.advance(1_400);
        check(dial.preview() != null, "network preview dropped before the radio could report");
        port.advance(350);
        check(dial.preview() == null && port.lastPreview() == null, "network preview kept past the report timeout");
        check(port.saved.isEmpty(), "saved a network dial that was never reported");
    }

    private static void failedWriteClearsThePreview() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        port.failNext = new IOException("Radio tuning is unavailable");
        dial.request(new Req(false, 7_074_300), true);
        port.advance(0);
        check(port.failures.size() == 1 && port.failures.get(0).equals("Radio tuning is unavailable"), "failure not reported");
        check(dial.preview() == null, "failed preview kept");
        check(!dial.hasWork(), "worker kept after the failure");
    }

    private static void disconnectKeepsOnlyTheConfirmedDial() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.beginGesture();
        dial.request(new Req(false, 7_074_300), true);
        port.advance(0);
        dial.confirmed(7_074_300, true);
        dial.request(new Req(false, 7_074_900), true); // queued behind the rate limit
        dial.reset();
        check(port.saved.size() == 1 && port.saved.get(0)[0] == 7_074_300 && port.saved.get(0)[1] == 0,
                "disconnect did not keep the confirmed dial quietly");
        check(port.lastPreview() == null, "preview kept after disconnect");
        port.advance(1_000);
        check(port.applied.size() == 1, "a queued write reached the next connection");
        check(port.saved.size() == 1, "settled again after disconnect");
    }

    private static void closedWorkerDropsTheRequest() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        port.closed = true;
        dial.beginGesture();
        dial.request(new Req(false, 7_074_300), true);
        port.advance(1_000);
        check(port.applied.isEmpty() && dial.preview() == null, "request survived a closed worker");
    }

    private static void offlineChangesAreTheCallersToSave() {
        Port port = new Port();
        SpectrumDialController<Req> dial = new SpectrumDialController<>(port);
        dial.request(new Req(false, 7_074_300), false);
        check(port.previews.isEmpty(), "a band change showed a drag preview");
        port.advance(0);
        check(!dial.confirmed(7_074_300, true), "a report outside a gesture was held back");
        check(!dial.confirmed(14_074_000, false), "an offline change was held back");
        port.advance(1_000);
        check(port.saved.isEmpty(), "the controller saved a change its caller owns");
    }
}
