package radio.yl3ask.ft8yl;

import android.app.Application;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import radio.yl3ask.ft8yl.log.LogTransfer;
import radio.yl3ask.ft8yl.ui.LogViewModel;
import static org.junit.Assert.*;

public class LogTransferTest {
    private static void await(String what, BooleanSupplier condition) {
        long until = android.os.SystemClock.elapsedRealtime() + 5000;
        while (!condition.getAsBoolean()) {
            if (android.os.SystemClock.elapsedRealtime() > until) fail(what + " timed out");
            android.os.SystemClock.sleep(10);
        }
    }

    @Test public void repeatedStartsShareOneTransfer() throws Exception {
        LogTransfer transfer = new LogTransfer("test");
        CountDownLatch release = new CountDownLatch(1);
        assertTrue(transfer.start(events -> {
            events.onShareStart(3, "three");
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return kotlin.Unit.INSTANCE;
        }));
        assertFalse("a second tap started another transfer", transfer.start(events -> kotlin.Unit.INSTANCE));
        await("progress", () -> transfer.getProgress().getValue().count == 3);
        release.countDown();
        await("finish", () -> !transfer.getProgress().getValue().running);
        assertTrue("a finished transfer refused the next one", transfer.start(events -> kotlin.Unit.INSTANCE));
    }

    @Test public void cancelStopsAtTheNextProgressReport() {
        LogTransfer transfer = new LogTransfer("test");
        int[] written = {0};
        transfer.start(events -> {
            for (int i = 1; i <= 100_000; i++) {
                if (!events.onShareProgress(100_000, i, "row")) break;
                written[0] = i;
                android.os.SystemClock.sleep(1);
            }
            return kotlin.Unit.INSTANCE;
        });
        await("first rows", () -> written[0] > 0);
        transfer.cancel();
        await("stop", () -> !transfer.getProgress().getValue().running);
        assertTrue(transfer.getCancelled());
        assertTrue("cancel did not stop the work", written[0] < 100_000);
    }

    @Test public void failureEndsTheTransferWithItsReason() {
        LogTransfer transfer = new LogTransfer("test");
        transfer.start(events -> { throw new IllegalStateException("file unreadable"); });
        await("stop", () -> !transfer.getProgress().getValue().running);
        assertEquals("file unreadable", transfer.getProgress().getValue().info);
    }

    @Test public void exportWritesTheLogAndWaitsForTheChooser() {
        Application app = (Application) InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        LogViewModel model = new LogViewModel(app);
        assertNotSame("export and import share progress", model.getExport(), model.getImport());
        model.search("NO-SUCH-CALL");
        assertTrue(model.share());
        await("export", () -> model.getExported().getValue() != null);
        File file = model.getExported().getValue();
        assertTrue(file.length() > 0);
        assertFalse("the import moved with the export", model.getImport().getProgress().getValue().running);
        model.shared(file);
        assertNull(model.getExported().getValue());
    }
}
