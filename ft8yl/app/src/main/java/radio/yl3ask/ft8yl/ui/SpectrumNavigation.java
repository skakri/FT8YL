package radio.yl3ask.ft8yl.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.PopupMenu;

import androidx.lifecycle.LifecycleOwner;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import radio.yl3ask.ft8yl.BandSelection;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState;
import radio.yl3ask.ft8yl.RadioState;
import radio.yl3ask.ft8yl.databinding.FragmentSpectrumBinding;
import radio.yl3ask.ft8yl.radio.DialFrequency;

/** One gesture owner across the AF waterfall and the wide spectrum. */
final class SpectrumNavigation implements View.OnTouchListener {
    private static final int[] SPANS = {6000, 12000, 24000, 48000, 80000};
    private static final int IDLE_MS = 8000;
    private final FragmentSpectrumBinding ui;
    private final MainViewModel model;
    private final View.OnTouchListener audio;
    private final int slop;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable returnToAudio = this::home;
    private ValueAnimator animation;
    private PopupMenu menu;
    private int span, audioSpan;
    private boolean enabled, held, touching, multi, wideStart;
    private float startX, startY, distance;
    private int initialSpan;
    private long startDial, target;
    // The CAT worker may already be writing A while B is queued and C is
    // under the finger. Either A or B can be confirmed before C is released.
    private final Set<Long> requested = new HashSet<>();
    private RadioState origin;
    private RadioPanelState route;

    @SuppressLint("ClickableViewAccessibility")
    SpectrumNavigation(FragmentSpectrumBinding ui, MainViewModel model, LifecycleOwner owner,
                       View.OnTouchListener audio) {
        this.ui = ui;
        this.model = model;
        this.audio = audio;
        slop = ViewConfiguration.get(ui.getRoot().getContext()).getScaledTouchSlop();
        ui.waterfallView.setOnTouchListener(this);
        ui.panadapter.controls(this, () -> step(-1), () -> step(1), () -> {
            held = !held;
            ui.panadapter.hold(held);
            idle();
        }, this::home);
        ui.spectrumSpan.setOnClickListener(v -> {
            cancelReturn();
            for (int next : SPANS) {
                if (next > span) {
                    zoom(next);
                    idle();
                    return;
                }
            }
            home();
        });
        ui.spectrumBand.setOnClickListener(this::bands);
        StateFlows.observe(owner, model.bands.getStates(), state ->
                ui.spectrumBand.setText(OperatingChips.bandLabel(state) + " ▾"));
    }

    static String kHz(int hz) {
        return hz % 1000 == 0 ? Integer.toString(hz / 1000)
                : String.format(Locale.ROOT, "%.1f", hz / 1000f);
    }

    void update(boolean bridge) {
        if (enabled && !bridge) pause();
        enabled = bridge;
        ui.spectrumSpan.setVisibility(bridge ? View.VISIBLE : View.GONE);
        ui.spectrumBand.setVisibility(bridge ? View.VISIBLE : View.GONE);
        RadioState state = RadioState.current();
        int af = state.receiveSpectrum.spanHz(state.phoneMode);
        if (!bridge || span <= audioSpan || span <= af) {
            audioSpan = af;
            if (span != af || wide()) zoom(af);
        } else {
            audioSpan = af;
            ui.panadapter.viewport(span);
        }
    }

    private boolean wide() { return ui.panadapter.getVisibility() == View.VISIBLE; }

    private void zoom(int hz) {
        span = Math.max(audioSpan, Math.min(80000, hz));
        ui.spectrumSpan.setText(kHz(span) + " kHz ▾");
        boolean show = span > audioSpan;
        if (show) ui.panadapter.viewport(span);
        if (show == wide()) return;
        ui.panadapter.setVisibility(show ? View.VISIBLE : View.GONE);
        ui.waterfallView.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        ui.columnarView.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        ui.rulerFrequencyView.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        if (show) {
            ui.panadapter.hold(held);
            ui.panadapter.start(model);
        } else {
            held = false;
            ui.panadapter.stop();
            ui.waterfallView.updateHistory();
        }
    }

    private void cancelReturn() {
        timer.removeCallbacks(returnToAudio);
        if (animation != null) animation.cancel();
        animation = null;
    }

    private void idle() {
        cancelReturn();
        if (wide() && !held && !touching && menu == null)
            timer.postDelayed(returnToAudio, IDLE_MS);
    }

    private void home() {
        cancelReturn();
        if (!wide()) return;
        animation = ValueAnimator.ofInt(span, audioSpan);
        animation.setDuration(280);
        animation.addUpdateListener(a -> zoom((int)a.getAnimatedValue()));
        animation.start();
    }

    void pause() {
        if (menu != null) menu.dismiss();
        cancelReturn();
        touching = false;
        requested.clear();
        target = 0;
        if (wide()) zoom(audioSpan);
    }

    private void bands(View anchor) {
        cancelReturn();
        BandSelection.State list = model.bands.getCurrent();
        RadioPanelState panel = model.radioPanel.getValue();
        RadioState state = RadioState.current();
        menu = new PopupMenu(anchor.getContext(), anchor);
        for (int i = 0; i < list.rows.size(); i++) {
            menu.getMenu().add(0, i, i, list.rows.get(i).getBandInfo());
        }
        menu.setOnMenuItemClickListener(item -> {
            if (canTune(panel, state)) model.requestReceiveDial(list.rows.get(item.getItemId()).band);
            return true;
        });
        menu.setOnDismissListener(ignored -> { menu = null; idle(); });
        menu.show();
    }

    // A previous drag can invalidate DSP and then publish its confirmed dial
    // between this drag's DOWN and UP. Keep the newer absolute target only
    // for that expected transition, never across a route or mode change.
    static boolean followsPending(RadioState origin, RadioState now, Set<Long> requested) {
        return !requested.isEmpty() && origin.sameSession(now) && origin.phoneMode == now.phoneMode
                && origin.isFT4 == now.isFT4 && origin.receiveSpectrum == now.receiveSpectrum
                && (now.band == origin.band || requested.contains(now.band));
    }

    private boolean canTune(RadioPanelState panel, RadioState state) {
        if (!enabled || panel == null || !panel.hasRadio() || panel.radio == null
                || !panel.sameRoute(model.radioPanel.getValue()) || !state.isCurrent()
                || model.receiveDigibrig() == null || !model.isRigConnected()) {
            ToastMessage.show(ui.getRoot().getContext().getString(R.string.spectrum_vfo_connect));
            return false;
        }
        if (model.isTransmitAudioActive() || model.ft8TransmitSignal.isActivated()) {
            ToastMessage.show("Disable TX to tune the spectrum");
            return false;
        }
        return true;
    }

    private void step(int direction) {
        RadioPanelState panel = model.radioPanel.getValue();
        RadioState state = RadioState.current();
        long hz = model.spectrumTarget(panel, false, state.band);
        tune(panel, state, DialFrequency.adjust(hz, 1, direction * span / 2));
        idle();
    }

    private void tune(RadioPanelState panel, RadioState state, long hz) {
        if (!canTune(panel, state)) return;
        model.beginSpectrumDialGesture();
        try {
            model.requestSpectrumDial(panel, false, hz);
            requested.add(hz);
        } finally {
            model.endSpectrumDialGesture();
        }
    }

    void preview() {
        if (wide() && target == 0)
            ui.panadapter.preview(model.spectrumTarget(model.radioPanel.getValue(), false, 0));
    }

    private static float distance(MotionEvent event) {
        return Math.max(1f, (float)Math.hypot(event.getX(1) - event.getX(0),
                event.getY(1) - event.getY(0)));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouch(View view, MotionEvent event) {
        if (!enabled) return view == ui.waterfallView && audio.onTouch(view, event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelReturn();
            touching = true;
            multi = false;
            wideStart = wide();
            origin = RadioState.current();
            route = model.radioPanel.getValue();
            long pending = model.spectrumTarget(route, false, 0);
            if (!requested.contains(pending)) requested.clear();
            startDial = pending > 0 ? pending : origin.band;
            startX = event.getX();
            startY = event.getY();
            target = 0;
        }
        if (!touching) return true;
        // The AF handlers already cancel their drag on the second finger.
        if (!wideStart && !multi) audio.onTouch(view, event);
        if (action == MotionEvent.ACTION_POINTER_DOWN && !multi) {
            multi = true;
            target = 0;
            preview();
            initialSpan = span;
            distance = distance(event);
        } else if (multi && event.getPointerCount() == 2 && action == MotionEvent.ACTION_MOVE) {
            zoom(Math.round(initialSpan * distance / distance(event)));
        } else if (wideStart && !multi && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            float dx = event.getX() - startX;
            if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(event.getY() - startY)) {
                target = DialFrequency.tuneWaterfall(startDial, dx, view.getWidth(), span, 1);
            } else target = 0;
            ui.panadapter.preview(target);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touching = false;
            if (action == MotionEvent.ACTION_UP && target > 0 && target != startDial) {
                RadioState now = RadioState.current();
                boolean continued = followsPending(origin, now, requested);
                tune(route, continued ? now : origin, target);
            }
            target = 0;
            preview();
            idle();
        }
        return true;
    }
}
