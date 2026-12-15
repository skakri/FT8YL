package radio.yl3ask.ft8yl;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class QthLookupTest {
    private final BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
    private final AtomicInteger updates = new AtomicInteger();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    private QthLookup blockedWorker() throws InterruptedException {
        QthLookup worker = new QthLookup(2, rows -> {
            started.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("lookup blocked");
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
            for (Ft8Message row : rows) row.fromWhere = "location " + row.callsignFrom;
        }, ui::add, updates::incrementAndGet);
        worker.submit(worker.generation(), Collections.singletonList(row("BUSY")));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        return worker;
    }

    private static Ft8Message row(String call) {
        Ft8Message row = new Ft8Message("CQ", call, "AA00");
        row.fromWhere = "";
        return row;
    }

    private Runnable nextRefresh() throws InterruptedException {
        Runnable refresh = ui.poll(5, TimeUnit.SECONDS);
        assertNotNull(refresh);
        return refresh;
    }

    @Test public void capturesBothBatchesAndBoundsWaitingRows() throws Exception {
        try (QthLookup worker = blockedWorker()) {
            long ticket = worker.generation();
            Ft8Message oldest = row("OLD"), first = row("A"), second = row("B");
            worker.submit(ticket, Collections.singletonList(oldest));
            ArrayList<Ft8Message> batch = new ArrayList<>();
            batch.add(first);
            worker.submit(ticket, batch);
            batch.clear();
            batch.add(second);
            worker.submit(ticket, batch);
            batch.clear();
            release.countDown();
            nextRefresh().run();
            nextRefresh().run();
            assertEquals("", oldest.fromWhere);
            assertEquals("location A", first.fromWhere);
            assertEquals("location B", second.fromWhere);
            assertEquals(2, updates.get());
        }
    }

    @Test public void clearRejectsActiveQueuedAndLateWork() throws Exception {
        try (QthLookup worker = blockedWorker()) {
            long before = worker.generation();
            Ft8Message old = row("OLD"), current = row("NEW");
            worker.submit(before, Collections.singletonList(old));
            worker.clear();
            worker.submit(before, Collections.singletonList(old));
            worker.submit(worker.generation(), Collections.singletonList(current));
            release.countDown();
            nextRefresh().run();
            assertEquals("", old.fromWhere);
            assertEquals("location NEW", current.fromWhere);
            assertEquals(1, updates.get());
        }
    }

    @Test public void delayedRefreshCannotOutliveHistoryOrSession() throws Exception {
        QthLookup worker = blockedWorker();
        Runnable afterClose;
        try (QthLookup ignored = worker) {
            release.countDown();
            Runnable afterClear = nextRefresh();
            worker.clear();
            afterClear.run();
            worker.submit(worker.generation(), Collections.singletonList(row("NEW")));
            afterClose = nextRefresh();
        }
        afterClose.run();
        assertEquals(0, updates.get());
    }
}
