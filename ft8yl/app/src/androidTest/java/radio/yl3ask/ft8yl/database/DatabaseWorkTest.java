package radio.yl3ask.ft8yl.database;

import android.app.Instrumentation;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.callsign.CallsignDatabase;
import radio.yl3ask.ft8yl.count.CountDbOpr;
import radio.yl3ask.ft8yl.log.ImportSharedLogs;
import radio.yl3ask.ft8yl.log.LogTransfer;

import static org.junit.Assert.*;

public class DatabaseWorkTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("worker timed out", latch.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            throw new AssertionError(error);
        }
    }

    @Test public void fullQueueRejectsOnMainAndCancellingFreesCapacity() {
        DatabaseWork work = new DatabaseWork("test-bounded", 1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        AtomicReference<Thread> worker = new AtomicReference<>();
        AtomicReference<RuntimeException> error = new AtomicReference<>();
        AtomicBoolean unexpected = new AtomicBoolean();
        work.execute(() -> {
            worker.set(Thread.currentThread());
            await(release);
        });
        runner.runOnMainSync(() -> {
            DatabaseWork.Request waiting = work.query(signal -> unexpected.getAndSet(true),
                    value -> unexpected.set(true), failure -> unexpected.set(true));
            work.execute(() -> unexpected.set(true), failure -> {
                if (Looper.myLooper() == Looper.getMainLooper()) error.set(failure);
                done.countDown();
            });
            waiting.cancel();
            work.query(signal -> Thread.currentThread(), thread -> {
                if (worker.get() != thread || thread == Thread.currentThread()
                        || Looper.myLooper() != Looper.getMainLooper()) unexpected.set(true);
                done.countDown();
            }, failure -> unexpected.set(true));
            release.countDown();
        });
        await(done);
        assertTrue(error.get() instanceof RejectedExecutionException);
        assertFalse(unexpected.get());
    }

    @Test public void closedDestinationSuppressesPostedSuccessAndFailure() {
        DatabaseWork work = DatabaseWork.ORDERED;
        AtomicBoolean delivered = new AtomicBoolean();
        CountDownLatch posted = new CountDownLatch(1);
        runner.runOnMainSync(() -> {
            DatabaseWork.Request success = work.query(signal -> 42,
                    result -> delivered.set(true), failure -> delivered.set(true));
            DatabaseWork.Request failure = work.query(signal -> { throw new IllegalStateException(); },
                    result -> delivered.set(true), error -> delivered.set(true));
            work.execute(posted::countDown);
            await(posted);
            success.cancel();
            failure.cancel();
        });
        runner.runOnMainSync(() -> assertFalse(delivered.get()));
    }

    @Test public void cancelRunningReadAndDeliverNextDatabaseFailureOnMain() {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        CountDownLatch failed = new CountDownLatch(1);
        AtomicBoolean delivered = new AtomicBoolean();
        DatabaseWork.Request read = DatabaseWork.ORDERED.query(signal -> {
            signal.setOnCancelListener(stopped::countDown);
            started.countDown();
            await(stopped);
            signal.throwIfCanceled();
            return 0;
        }, value -> delivered.set(true), error -> delivered.set(true));
        await(started);
        runner.runOnMainSync(read::cancel);
        SQLiteDatabase closed = SQLiteDatabase.create(null);
        closed.close();
        CountDbOpr.load(closed, charts -> delivered.set(true), error -> {
            if (Looper.myLooper() == Looper.getMainLooper()) failed.countDown();
        });
        await(failed);
        assertFalse(delivered.get());
    }

    @Test public void initialImportPrecedesCountryQuery() {
        try (CallsignDatabase countries = new CallsignDatabase(runner.getTargetContext(), null, null, 1)) {
            CountDownLatch done = new CountDownLatch(1);
            countries.getCallsignInformation("YL3ASK", info -> {
                if (Looper.myLooper() == Looper.getMainLooper() && info.CountryNameEn != null) done.countDown();
            });
            await(done);
        }
    }

    @Test public void queuedGridReadsSeePriorWritesAndKeepNewerDecodes() {
        String first = "TEST32A";
        String second = "TEST32B";
        try (DatabaseOpr log = new DatabaseOpr(runner.getTargetContext(), null, null, 16)) {
            CountDownLatch blocked = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(1);
            DatabaseWork.ORDERED.execute(() -> {
                blocked.countDown();
                await(release);
            });
            await(blocked);
            log.addCallsignQTH(first, "KO26");
            log.getCallsignQTH(first);
            log.addCallsignQTH(second, "KO27");
            log.getCallsignQTH(second);
            GeneralVariables.addCallsignAndGrid(second, "KO28");
            DatabaseWork.ORDERED.execute(done::countDown);
            release.countDown();
            await(done);
            assertEquals("KO26", GeneralVariables.callsignAndGrids.get(first));
            assertEquals("KO28", GeneralVariables.callsignAndGrids.get(second));
        } finally {
            GeneralVariables.callsignAndGrids.remove(first);
            GeneralVariables.callsignAndGrids.remove(second);
        }
    }

    @Test public void largeImportOverlapsCountsAndDuplicateWrites() {
        try (DatabaseOpr log = new DatabaseOpr(runner.getTargetContext(), null, null, 16)) {
            SQLiteDatabase db = log.getDb();
            CountDownLatch initialized = new CountDownLatch(1);
            DatabaseWork.ORDERED.execute(initialized::countDown);
            await(initialized);
            int size = 3000;
            StringBuilder adif = new StringBuilder("<EOH>");
            for (int i = 0; i < size; i++) {
                adif.append("<CALL:6>N").append(10000 + i)
                        .append("<MODE:3>FT8<QSO_DATE:8>20261216<TIME_ON:6>123456<BAND:3>20m<EOR>");
            }
            byte[] data = adif.toString().getBytes(StandardCharsets.UTF_8);
            CountDownLatch finished = new CountDownLatch(2);
            AtomicBoolean mainIo = new AtomicBoolean();
            LogTransfer transfer = new LogTransfer("test-import");
            assertTrue(transfer.start(events -> {
                if (Looper.myLooper() == Looper.getMainLooper()) mainIo.set(true);
                new ImportSharedLogs(log).doImport(new ByteArrayInputStream(data), events);
                finished.countDown();
                return kotlin.Unit.INSTANCE;
            }));
            DatabaseWork.ORDERED.execute(() -> {
                if (Looper.myLooper() == Looper.getMainLooper()) mainIo.set(true);
                new ImportSharedLogs(log).doImport(new ByteArrayInputStream(data), null);
                finished.countDown();
            });
            AtomicReference<RuntimeException> failure = new AtomicReference<>();
            CountDownLatch counted = new CountDownLatch(1);
            AtomicReference<ArrayList<CountDbOpr.CountInfo>> result = new AtomicReference<>();
            runner.runOnMainSync(() -> CountDbOpr.load(db, charts -> {
                if (Looper.myLooper() == Looper.getMainLooper()) result.set(charts);
                counted.countDown();
            }, error -> {
                failure.set(error);
                counted.countDown();
            }));
            await(finished);
            await(counted);
            assertNull(failure.get());
            assertFalse(mainIo.get());
            assertEquals(size, transfer.getProgress().getValue().position);
            assertEquals(size, DatabaseUtils.queryNumEntries(db, "QSLTable"));
            assertEquals(size, DatabaseUtils.queryNumEntries(db, "QslCallsigns"));
            assertEquals(size, result.get().get(0).values.get(1).value);
            assertEquals(size, result.get().get(7).values.get(0).value);
        }
    }
}
