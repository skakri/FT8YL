package radio.yl3ask.ft8yl;

import android.app.Instrumentation;
import android.content.Intent;
import androidx.lifecycle.Lifecycle;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import androidx.lifecycle.ViewModelProvider;
import radio.yl3ask.ft8yl.log.LogTransfer;
import radio.yl3ask.ft8yl.ui.LogViewModel;
import radio.yl3ask.ft8yl.ui.ShareLogsProgressDialog;

import static org.junit.Assert.*;

/** Run on an emulator with microphone permission and no radio configured. */
public class RadioSessionTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private final AppContext app = (AppContext) runner.getTargetContext().getApplicationContext();

    // The waterfall renders continuously. Wait for lifecycle events, not an idle renderer.
    private void await(String description, BooleanSupplier condition) {
        boolean[] ready = new boolean[1];
        for (int i = 0; i < 100; i++) {
            runner.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            android.os.SystemClock.sleep(100);
        }
        fail(description);
    }

    /** Every hosted fragment that keeps a model must hold its activity's, never one of its own. */
    private void fragmentsShare(MainActivity activity, MainViewModel model) throws Exception {
        androidx.fragment.app.Fragment host = activity.getSupportFragmentManager()
                .findFragmentById(R.id.fragmentContainerView);
        assertNotNull(host);
        assertSame(model, activity.radioModel());
        for (androidx.fragment.app.Fragment fragment : host.getChildFragmentManager().getFragments()) {
            for (Class<?> type = fragment.getClass(); type != null; type = type.getSuperclass()) {
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    if (field.getType() != MainViewModel.class) continue;
                    field.setAccessible(true);
                    Object held = field.get(fragment);
                    if (held != null) assertSame(fragment.getClass().getSimpleName() + " has another model", model, held);
                }
            }
        }
    }

    private MainActivity resumed(MainActivity previous) {
        AtomicReference<MainActivity> current = new AtomicReference<>();
        await("MainActivity did not resume", () -> {
            for (android.app.Activity activity : ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)) {
                if (activity instanceof MainActivity && activity != previous) {
                    current.set((MainActivity) activity);
                    return true;
                }
            }
            return false;
        });
        return current.get();
    }

    @Test public void serviceStopDuringRecreationCreatesNoSession() throws Exception {
        Intent launch = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        app.startActivity(launch);
        MainActivity first = resumed(null);
        await("Session startup", () -> app.session != null && Boolean.TRUE.equals(app.session.model.coreInitialized.getValue()));
        RadioSession original = app.session;
        // Recents restoration racing service shutdown: the recreated activity's fragments attach
        // while the session closes, and must not start another one.
        runner.runOnMainSync(() -> {
            first.recreate();
            app.stopService(new Intent(app, FT8ForegroundService.class));
        });
        await("Session shutdown", () -> app.session == null);
        android.os.SystemClock.sleep(1000);
        runner.runOnMainSync(() -> assertNull("shutdown left a replacement session", app.session));
        app.startActivity(launch);
        MainActivity relaunched = resumed(null);
        await("Deliberate launch", () -> app.session != null && Boolean.TRUE.equals(app.session.model.coreInitialized.getValue()));
        runner.runOnMainSync(() -> {
            assertNotSame(original, app.session);
            try { fragmentsShare(relaunched, app.session.model); } catch (Exception e) { throw new AssertionError(e); }
            relaunched.finish();
            app.stopService(new Intent(app, FT8ForegroundService.class));
        });
        await("Final shutdown", () -> app.session == null);
    }

    @Test public void backgroundRotationAndServiceStop() throws Exception {
        Intent launch = new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        app.startActivity(launch);
        MainActivity first = resumed(null);
        await("Session startup", () -> app.session != null && Boolean.TRUE.equals(app.session.model.coreInitialized.getValue()));
        RadioSession original = app.session;
        // The process owns crash handling; the session owns its log servers.
        SseServer firstSse = GeneralVariables.sseServer;
        assertNotNull("session did not start its SSE server", firstSse);
        assertTrue(firstSse.isAlive());
        assertTrue(Thread.getDefaultUncaughtExceptionHandler() instanceof radio.yl3ask.ft8yl.utils.CrashHandler);
        // A timer restart invalidates in-flight decodes even if the listener object survives.
        java.lang.reflect.Field field = original.model.ft8SignalListener.getClass()
                .getDeclaredField("timerGeneration");
        field.setAccessible(true);
        java.util.concurrent.atomic.AtomicLong generation =
                (java.util.concurrent.atomic.AtomicLong) field.get(original.model.ft8SignalListener);
        long beforeRotation = generation.get();
        // An export dialog follows only its own transfer and leaves no observer once dismissed.
        LogTransfer export = new LogTransfer("test-export");
        CountDownLatch exporting = new CountDownLatch(1);
        export.start(events -> {
            try { exporting.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return kotlin.Unit.INSTANCE;
        });
        ShareLogsProgressDialog[] dialogs = new ShareLogsProgressDialog[1];
        Lifecycle[] shown = new Lifecycle[1];
        runner.runOnMainSync(() -> {
            dialogs[0] = new ShareLogsProgressDialog(first, export, false);
            dialogs[0].show();
            shown[0] = dialogs[0].getLifecycle(); // a dismissed dialog starts a fresh one
        });
        await("Dialog observing", () -> export.getObservers().getValue() == 1);
        new LogTransfer("test-import").cancel(); // another transfer's end is not this dialog's
        exporting.countDown();
        await("Dialog dismissal", () -> export.getObservers().getValue() == 0);
        runner.runOnMainSync(() -> {
            assertFalse(dialogs[0].isShowing());
            assertEquals(Lifecycle.State.DESTROYED, shown[0].getCurrentState());
        });
        LogViewModel[] logs = new LogViewModel[1];
        // Opening the operating panel, and opening it again, renders the bands without tuning,
        // saving or starting a request.
        BandSelection.State bandsBefore = original.model.bands.getCurrent();
        long dialBefore = RadioState.current().band;
        for (int i = 0; i < 2; i++) {
            radio.yl3ask.ft8yl.ui.SettingsPanelDialog[] panel = new radio.yl3ask.ft8yl.ui.SettingsPanelDialog[1];
            runner.runOnMainSync(() -> panel[0] = radio.yl3ask.ft8yl.ui.OperatingSettings.open(first, original.model));
            android.os.SystemClock.sleep(300);
            runner.runOnMainSync(() -> {
                assertEquals("showing the band list changed the selection", bandsBefore, original.model.bands.getCurrent());
                assertEquals(dialBefore, RadioState.current().band);
            });
            runner.runOnMainSync(() -> panel[0].dismiss());
            android.os.SystemClock.sleep(200);
        }
        // The volume dialog shows the saved level, follows changes made elsewhere without saving
        // them again, and a recreated dialog starts from the latest value.
        java.util.List<String> volumeWrites = new java.util.ArrayList<>();
        radio.yl3ask.ft8yl.settings.SettingsRepository volume =
                new radio.yl3ask.ft8yl.settings.SettingsRepository((key, value, secret) -> volumeWrites.add(value));
        volume.load("volumeValue", "35");
        radio.yl3ask.ft8yl.ui.SetVolumeDialog[] volumeDialog = new radio.yl3ask.ft8yl.ui.SetVolumeDialog[1];
        runner.runOnMainSync(() -> {
            volumeDialog[0] = new radio.yl3ask.ft8yl.ui.SetVolumeDialog(first, volume);
            volumeDialog[0].show();
            assertEquals(35, ((android.widget.SeekBar) volumeDialog[0].findViewById(R.id.volumeSeekBar)).getProgress());
        });
        runner.runOnMainSync(() -> volume.setVolumePercent(50)); // the other dialog, in the tracker
        await("Volume shown", () -> ((android.widget.SeekBar) volumeDialog[0].findViewById(R.id.volumeSeekBar)).getProgress() == 50);
        assertEquals("rendering a saved value saved it again", java.util.Collections.singletonList("50"), volumeWrites);
        runner.runOnMainSync(() -> {
            volumeDialog[0].dismiss();
            volumeDialog[0] = new radio.yl3ask.ft8yl.ui.SetVolumeDialog(first, volume);
            volumeDialog[0].show();
            assertEquals(50, ((android.widget.SeekBar) volumeDialog[0].findViewById(R.id.volumeSeekBar)).getProgress());
            volumeDialog[0].dismiss();
        });
        await("Volume dialog released", () -> volume.getObservers().getValue() == 0);
        assertEquals(1, volumeWrites.size());
        runner.runOnMainSync(() -> {
            MainViewModel model = original.model;
            assertNotNull(model.ft8TransmitSignal);
            assertNotNull(model.ft8SignalListener);
            assertNotNull(model.spectrumListener);
            assertFalse("the session has no band rows", model.bands.getCurrent().rows.isEmpty());
            logs[0] = new ViewModelProvider(first).get(LogViewModel.class);
            first.recreate();
        });
        MainActivity second = resumed(first);
        runner.runOnMainSync(() -> {
            try { fragmentsShare(second, original.model); } catch (Exception e) { throw new AssertionError(e); }
            assertSame(original.model, RadioSession.model(second));
            assertSame("rotation lost the log screen state", logs[0], new ViewModelProvider(second).get(LogViewModel.class));
            assertEquals("Rotation reset capture", beforeRotation, generation.get());
            assertSame("recreation started another SSE server", firstSse, GeneralVariables.sseServer);
            assertTrue(Thread.getDefaultUncaughtExceptionHandler() instanceof radio.yl3ask.ft8yl.utils.CrashHandler);
            second.moveTaskToBack(true);
        });
        await("Background", () -> second.getLifecycle().getCurrentState() == Lifecycle.State.CREATED);
        app.startActivity(launch);
        MainActivity active = resumed(null);
        runner.runOnMainSync(() -> {
            assertSame(original.model, RadioSession.model(active));
            active.finish();
        });
        await("Activity destruction", active::isDestroyed);
        // A slow pending release must neither stall the main looper nor overlap a new core.
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        original.model.transmit.ptt.execute(() -> {
            blocked.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        assertTrue(blocked.await(2, TimeUnit.SECONDS));
        try {
            long start = android.os.SystemClock.elapsedRealtime();
            runner.runOnMainSync(() -> {
                assertSame(original, app.session);
                assertTrue(app.stopService(new Intent(app, FT8ForegroundService.class)));
            });
            await("Session shutdown", () -> app.session == null);
            assertTrue("Service blocked the main thread",
                    android.os.SystemClock.elapsedRealtime() - start < 1500);
            assertFalse(original.model.coreInitialized.getValue());
            assertFalse("a cleared session kept its SSE port", firstSse.isAlive());
            assertNull(GeneralVariables.sseServer);
            android.os.SystemClock.sleep(500);
            assertNull("something replaced the session during shutdown", app.session);
            app.startActivity(launch);
            resumed(null);
            runner.runOnMainSync(() -> {
                assertNotSame(original, app.session);
                assertFalse(app.session.model.coreInitialized.getValue());
            });
        } finally {
            release.countDown();
        }
        await("Replacement startup", () -> Boolean.TRUE.equals(app.session.model.coreInitialized.getValue()));
        assertNull(original.model.ft8TransmitSignal);
        assertNull("a cleared session still hands out its transmitter", original.model.transmitter.get());
        MainActivity replacement = resumed(null);
        MainViewModel replacementModel = app.session.model;
        runner.runOnMainSync(() -> {
            try { fragmentsShare(replacement, replacementModel); } catch (Exception e) { throw new AssertionError(e); }
        });
        SseServer replacementSse = GeneralVariables.sseServer;
        assertNotNull(replacementSse);
        assertNotSame(firstSse, replacementSse);
        assertTrue("replacement session could not bind its SSE port", replacementSse.isAlive());
        runner.runOnMainSync(replacement::finish);
        await("Replacement destruction", replacement::isDestroyed);
        runner.runOnMainSync(() -> app.stopService(new Intent(app, FT8ForegroundService.class)));
        await("Replacement shutdown", () -> app.session == null);
        assertNull(replacementModel.transmitter.get());
        assertNull(GeneralVariables.sseServer);
        assertFalse(replacementSse.isAlive());
        assertFalse("shutdown leaves the recorder running", replacementModel.hamRecorder.isRunning());
        assertFalse(GeneralVariables.mutablePower.hasObservers());
        assertEquals("a closed session still follows the volume", 0, (int) AppContext.settings().getObservers().getValue());
    }
}
