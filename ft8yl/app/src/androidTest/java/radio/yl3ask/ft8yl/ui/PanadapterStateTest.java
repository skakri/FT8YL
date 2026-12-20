package radio.yl3ask.ft8yl.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.view.MotionEvent;
import android.view.LayoutInflater;
import android.view.ContextThemeWrapper;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.LifecycleOwner;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.RadioState;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.FragmentSpectrumBinding;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class PanadapterStateTest {
    @Test public void wideContrastUsesHalfDbLevelsAndBackfillLeavesLiveFloorAlone() {
        SpectrumColors.IqLevels levels = new SpectrumColors.IqLevels();
        byte[] row = new byte[100];
        java.util.Arrays.fill(row, (byte)80);
        row[50] = (byte)164;
        assertEquals(80f, levels.floor(row, 0, row.length, true, true), 0);
        assertEquals(31, SpectrumColors.IqLevels.level(80, 80));
        assertEquals(254, SpectrumColors.IqLevels.level(164, 80));
        assertEquals(0, SpectrumColors.IqLevels.level(68, 80));
        java.util.Arrays.fill(row, (byte)120);
        assertEquals(120f, levels.floor(row, 0, row.length, false, false), 0);
        java.util.Arrays.fill(row, (byte)90);
        assertEquals(82f, levels.floor(row, 0, row.length, true, false), 0);
        assertEquals(90f, levels.floor(row, 0, row.length, true, true), 0);
        assertEquals(0xff000000, SpectrumColors.color(0));
        assertEquals(0xff00ffff, SpectrumColors.color(191));
        assertEquals(0xffffffff, SpectrumColors.color(255));
    }

    private static final class Screen implements LifecycleOwner {
        final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
        @Override public Lifecycle getLifecycle() { return lifecycle; }
    }

    private static final class Offline extends MainViewModel {
        Offline(android.app.Application app) { super(app); }
        void close() { onCleared(); }
    }

    private static void touch(View view, int action, float x) {
        MotionEvent event = MotionEvent.obtain(0, 0, action, x, 60, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    private static void pinch(View view, int action, int separation) {
        MotionEvent.PointerProperties[] ids = new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] positions = new MotionEvent.PointerCoords[2];
        for (int i = 0; i < 2; i++) {
            ids[i] = new MotionEvent.PointerProperties();
            ids[i].id = i;
            positions[i] = new MotionEvent.PointerCoords();
            positions[i].x = 100 + i * separation;
            positions[i].y = 60;
        }
        if (action != MotionEvent.ACTION_MOVE) action |= 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        MotionEvent event = MotionEvent.obtain(0, 0, action, 2, ids, positions,
                0, 0, 1, 1, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    @Test public void pinchFromAudioDoesNotFinishAsASwipe() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            Screen screen = new Screen();
            Offline model = new Offline((android.app.Application)runner.getTargetContext().getApplicationContext());
            ContextThemeWrapper context = new ContextThemeWrapper(runner.getTargetContext(), R.style.Theme_FT8YL);
            FragmentSpectrumBinding ui = FragmentSpectrumBinding.inflate(LayoutInflater.from(context));
            java.util.List<Integer> audio = new java.util.ArrayList<>();
            SpectrumNavigation nav = new SpectrumNavigation(ui, model, screen, (v, e) -> {
                audio.add(e.getActionMasked());
                return true;
            });
            try {
                screen.lifecycle.setCurrentState(Lifecycle.State.STARTED);
                nav.update(true);
                long before = RadioState.current().band;
                View af = ui.waterfallView;
                touch(af, MotionEvent.ACTION_DOWN, 100);
                pinch(af, MotionEvent.ACTION_POINTER_DOWN, 400);
                pinch(af, MotionEvent.ACTION_MOVE, 200);
                pinch(af, MotionEvent.ACTION_MOVE, 100);
                pinch(af, MotionEvent.ACTION_POINTER_UP, 100);
                touch(af, MotionEvent.ACTION_MOVE, 350);
                touch(af, MotionEvent.ACTION_UP, 350);
                assertEquals(java.util.Arrays.asList(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN), audio);
                assertEquals("12 kHz ▾", ui.spectrumSpan.getText().toString());
                assertEquals(View.VISIBLE, ui.panadapter.getVisibility());
                assertEquals(before, RadioState.current().band);
            } finally {
                nav.pause();
                screen.lifecycle.setCurrentState(Lifecycle.State.DESTROYED);
                model.close();
            }
        });
    }

    @Test public void wideDragPreviewsBeyondCaptureAndCancelKeepsDial() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            Screen screen = new Screen();
            Offline model = new Offline((android.app.Application)runner.getTargetContext().getApplicationContext());
            ContextThemeWrapper context = new ContextThemeWrapper(runner.getTargetContext(), R.style.Theme_FT8YL);
            FragmentSpectrumBinding ui = FragmentSpectrumBinding.inflate(LayoutInflater.from(context));
            SpectrumNavigation nav = new SpectrumNavigation(ui, model, screen, (v, e) -> true);
            try {
                screen.lifecycle.setCurrentState(Lifecycle.State.STARTED);
                nav.update(true);
                long before = RadioState.current().band;
                assertEquals("3 kHz ▾", ui.spectrumSpan.getText().toString());
                for (int i = 0; i < 5; i++) ui.spectrumSpan.performClick();
                assertEquals("80 kHz ▾", ui.spectrumSpan.getText().toString());
                View plot = ui.panadapter.getChildAt(0);
                ViewGroup bar = (ViewGroup)ui.panadapter.getChildAt(1);
                TextView label = (TextView)bar.getChildAt(1);
                plot.layout(0, 0, 1000, 600);
                String confirmed = label.getText().toString();
                touch(plot, MotionEvent.ACTION_DOWN, 900);
                touch(plot, MotionEvent.ACTION_MOVE, 150);
                assertEquals("→ " + radio.yl3ask.ft8yl.radio.DialFrequency.format(before + 60000),
                        label.getText().toString());
                touch(plot, MotionEvent.ACTION_CANCEL, 150);
                assertEquals(confirmed, label.getText().toString());
                assertEquals(before, RadioState.current().band);
                bar.getChildAt(3).performClick();
                assertEquals("Held", ((TextView)bar.getChildAt(3)).getText().toString());
                nav.pause();
                assertEquals(View.GONE, ui.panadapter.getVisibility());
                assertEquals(View.VISIBLE, ui.waterfallView.getVisibility());
                nav.update(false);
                assertEquals(View.GONE, ui.spectrumSpan.getVisibility());
                assertEquals(View.GONE, ui.spectrumBand.getVisibility());
            } finally {
                nav.pause();
                screen.lifecycle.setCurrentState(Lifecycle.State.DESTROYED);
                model.close();
            }
        });
    }

    @Test public void onlyContinuousRouterCaptureCanBackfillAfterAudioView() {
        PanadapterView.CaptureWindow capture = new PanadapterView.CaptureWindow();
        capture.begin(true);
        assertTrue(capture.accept());
        assertEquals(384, capture.historyLimit());
        capture.begin(false); // disconnected or older bridge
        assertTrue(capture.accept());
        assertEquals(1, capture.historyLimit());
        capture.begin(true);
        capture.retuned();
        assertFalse(capture.accept());
        assertEquals(0, capture.historyLimit());
    }

    @Test public void rapidRetunesRestartCaptureDrainAndRejectStaleBackfill() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            PanadapterView view = new PanadapterView(runner.getTargetContext(), null);
            PanadapterView.Plot plot = (PanadapterView.Plot) view.getChildAt(0);
            view.viewport(6000);
            plot.layout(0, 0, 600, 800);
            view.confirmDial(7000000);
            byte[] old = new byte[604];
            old[4] = 60;
            plot.append(old, 6000, 1500, 384);
            view.preview(7002000);
            view.confirmDial(7001000);
            TextView label = (TextView)((ViewGroup)view.getChildAt(1)).getChildAt(1);
            assertEquals("→ 07.002000", label.getText().toString());
            PanadapterView.CaptureWindow window = new PanadapterView.CaptureWindow();
            window.retuned();
            for (int i = 0; i < 5; i++) assertFalse(window.accept());
            view.confirmDial(7002000);
            window.retuned();
            for (int i = 0; i < 8; i++) assertFalse(window.accept());
            assertTrue(window.accept());
            byte[] batch = new byte[1204];
            batch[1] = 1;
            batch[3] = 1;
            batch[604] = 65;
            plot.append(batch, 12000, 1500, window.historyLimit());
            int previous = (plot.head + 1) % 384;
            assertEquals(7001500, plot.centers[previous], 0);
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(60, 0)), plot.image.getPixel(0, previous));
            assertTrue(window.accept());
            plot.append(batch, 12000, 1500, window.historyLimit());
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(65, 0)), plot.image.getPixel(0, (plot.head + 1) % 384));
        });
    }

    @Test public void previousConfirmationIsAllowedButUnrelatedTuningIsNot() {
        try (RadioState.Writer radio = RadioState.openSession()) {
            radio.tune(7000000);
            RadioState origin = RadioState.current();
            java.util.Set<Long> requested = new java.util.HashSet<>(java.util.Arrays.asList(7000500L, 7001000L));
            radio.invalidate();
            assertTrue(SpectrumNavigation.followsPending(origin, RadioState.current(), requested));
            radio.tune(7000500);
            assertTrue(SpectrumNavigation.followsPending(origin, RadioState.current(), requested));
            radio.tune(7001000);
            assertTrue(SpectrumNavigation.followsPending(origin, RadioState.current(), requested));
            radio.tune(7004000);
            assertFalse(SpectrumNavigation.followsPending(origin, RadioState.current(), requested));
            radio.tune(7001000);
            radio.mode(true, false);
            assertFalse(SpectrumNavigation.followsPending(origin, RadioState.current(), requested));
        }
    }

    @Test public void confirmedRetuneKeepsOverlappingRowsAtTheirRfFrequency() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            PanadapterView view = new PanadapterView(runner.getTargetContext(), null);
            PanadapterView.Plot plot = (PanadapterView.Plot) view.getChildAt(0);
            view.viewport(80000);
            view.confirmDial(7000000);
            plot.layout(0, 0, 800, 2000);
            byte[] old = new byte[804];
            old[4 + 680] = 70;
            for (int i = 0; i < 384; i++) plot.append(old, 80000, 0, 384);
            view.confirmDial(7010000);
            byte[] fresh = new byte[804];
            fresh[4 + 580] = 70;
            for (int i = 0; i < 30; i++) plot.append(fresh, 80000, 0, 384);
            assertEquals(384, plot.count);
            Bitmap frame = Bitmap.createBitmap(800, 2000, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(frame);
            plot.pending = 0;
            plot.draw(canvas);
            int top = plot.top + Math.round(28 * view.getResources().getDisplayMetrics().density);
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(70, 0)), frame.getPixel(580, top + 25));
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(70, 0)), frame.getPixel(580, 1500));
            assertEquals(SpectrumColors.color(0), frame.getPixel(680, 1500));
            assertEquals("No invented history in the new slice", 0, frame.getPixel(750, 1500));

            view.confirmDial(14000000);
            frame.eraseColor(0);
            plot.draw(canvas);
            assertEquals(0, frame.getPixel(580, 1500));
            view.confirmDial(7000000);
            frame.eraseColor(0);
            plot.draw(canvas);
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(70, 0)), frame.getPixel(680, 1500));
            assertEquals(SpectrumColors.color(0), frame.getPixel(750, 1500));
        });
    }

    @Test public void liveTraceAndBackfillStayAlignedAfterPanAndResize() {
        android.app.Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        runner.runOnMainSync(() -> {
            PanadapterView view = new PanadapterView(runner.getTargetContext(), null);
            PanadapterView.Plot plot = (PanadapterView.Plot) view.getChildAt(0);
            plot.layout(0, 0, 1080, 1800);
            byte[] batch = new byte[4 + 3 * 1080];
            batch[1] = 1;
            batch[3] = 2;
            batch[4] = 70;
            batch[4 + 1080] = 50;
            batch[4 + 2160] = 30;
            plot.append(batch, 20000, 1250.25f, 384);
            assertEquals(3, plot.count);
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(70, 0)), plot.image.getPixel(0, plot.head));
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(50, 0)), plot.image.getPixel(0, 0));
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(30, 0)), plot.image.getPixel(0, 1));
            assertTrue(plot.target[0] < plot.target[1]);
            for (int i = 0; i < 390; i++) plot.append(new byte[1084], 20000, 1250.25f, 384);
            assertEquals(384, plot.count);
            plot.append(batch, 20000, -1000f, 384);
            assertEquals(384, plot.count);
            assertEquals(SpectrumColors.color(SpectrumColors.IqLevels.level(50, 0)), plot.image.getPixel(0, (plot.head + 1) % 384));
            assertEquals(-1000f, plot.imageOffset, 0f);
            plot.layout(0, 0, 2400, 1080);
            assertEquals(2048, plot.pixels.length);
            assertEquals(0, plot.count);
            plot.append(new byte[2052], 2500, 1250f, 384);
            assertEquals(1, plot.count);
            plot.layout(0, 0, 2400, 900);
            assertEquals(1, plot.count);
        });
    }
}
