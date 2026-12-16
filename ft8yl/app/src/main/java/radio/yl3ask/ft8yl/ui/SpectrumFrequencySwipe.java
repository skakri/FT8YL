package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;

/** Previews a relative audio-frequency adjustment and saves it when the swipe ends. */
final class SpectrumFrequencySwipe implements View.OnTouchListener {
    private static final int MIN_HZ = 100;
    private static final int MAX_HZ = 2900;

    private final MainViewModel viewModel;
    private final WaterfallView waterfall;
    private final ColumnarView spectrum;
    private final RulerFrequencyView ruler;
    private final Runnable hideGuide = () -> showGuide(-1);
    private final int touchSlop;

    private boolean tracking;
    private boolean dragging;
    private float startX;
    private float startY;
    private float startFrequency;

    SpectrumFrequencySwipe(MainViewModel viewModel, WaterfallView waterfall, ColumnarView spectrum,
                           RulerFrequencyView ruler) {
        this.viewModel = viewModel;
        this.waterfall = waterfall;
        this.spectrum = spectrum;
        this.ruler = ruler;
        touchSlop = ViewConfiguration.get(waterfall.getContext()).getScaledTouchSlop();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouch(View view, MotionEvent event) {
        if (RadioState.current().phoneMode) {
            if (tracking) showGuide(-1);
            tracking = dragging = false;
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                ToastMessage.clearFrequency();
                tracking = view.getWidth() > 0 && viewModel.ft8TransmitSignal != null;
                dragging = false;
                startX = event.getX();
                startY = event.getY();
                startFrequency = GeneralVariables.getBaseFrequency();
                return tracking;
            case MotionEvent.ACTION_MOVE:
                int previewHz = updateDrag(view, event);
                if (previewHz > 0) showGuide(previewHz);
                return true;
            case MotionEvent.ACTION_UP:
                int frequency = updateDrag(view, event);
                if (frequency > 0) {
                    showGuide(frequency);
                    if (viewModel.ft8TransmitSignal != null && frequency != Math.round(GeneralVariables.getBaseFrequency())) {
                        viewModel.ft8TransmitSignal.setBaseFrequency(frequency);
                        if (ruler != null) ruler.setFreq(frequency);
                        ToastMessage.showFrequency(view.getContext().getString(R.string.sound_frequency_is_set_to, frequency));
                    }
                } else if (tracking) {
                    view.performClick();
                }
                tracking = false;
                dragging = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) showGuide(-1);
                tracking = false;
                dragging = false;
                return true;
            default:
                return true;
        }
    }

    private int updateDrag(View view, MotionEvent event) {
        if (!tracking || view.getWidth() <= 0) return -1;
        float dx = event.getX() - startX;
        if (!dragging) {
            float dy = event.getY() - startY;
            if (Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) tracking = false;
            if (!tracking || Math.abs(dx) <= touchSlop) return -1;
            dragging = true;
        }
        float adjustment = dx * SpectrumListener.DISPLAY_MAX_HZ / view.getWidth() * 0.5f;
        int frequency = Math.round(startFrequency + adjustment);
        return Math.max(MIN_HZ, Math.min(MAX_HZ, frequency));
    }

    private void showGuide(int hz) {
        waterfall.removeCallbacks(hideGuide);
        if (hz > 0) waterfall.postDelayed(hideGuide, 9600);
        waterfall.showFrequencyGuide(hz);
        spectrum.showFrequencyGuide(hz);
    }
}
