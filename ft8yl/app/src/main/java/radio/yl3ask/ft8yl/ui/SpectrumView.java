package radio.yl3ask.ft8yl.ui;
/**
 * Custom view with waterfall, frequency bars and ruler.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.lifecycle.LifecycleOwner;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;

public class SpectrumView extends ConstraintLayout {
    private final ColumnarView columnarView;
    private final CompoundButton controlShowMessageSwitch;
    private final WaterfallView waterfallView;
    private final RulerFrequencyView rulerFrequencyView;

    public SpectrumView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        View.inflate(context, R.layout.spectrum_layout, this);
        columnarView = findViewById(R.id.controlColumnarView);
        waterfallView = findViewById(R.id.controlWaterfallView);
        rulerFrequencyView = findViewById(R.id.controlRulerFrequencyView);
        controlShowMessageSwitch = findViewById(R.id.controlShowMessageSwitch);

        TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.SpectrumView);
        boolean simple = ta.getInt(R.styleable.SpectrumView_spectrumMode, 0) == 0;
        ta.recycle();
        controlShowMessageSwitch.setVisibility(simple ? View.GONE : View.VISIBLE);
    }

    /**
     * Shows the receiver's spectrum for as long as {@code owner} lives. The core must be ready; the
     * view need not have a size yet, it catches up on the history once it gets one.
     */
    @SuppressLint("ClickableViewAccessibility")
    public void run(MainViewModel mainViewModel, LifecycleOwner owner) {
        SpectrumListener listener = mainViewModel.spectrumListener;
        waterfallView.setFadeLabelsAtBottom(true);
        waterfallView.setSpectrumSource(listener);
        rulerFrequencyView.setFreq(Math.round(GeneralVariables.getBaseFrequency()));
        controlShowMessageSwitch.setOnCheckedChangeListener((button, on) -> mainViewModel.setMarkMessages(on));
        waterfallView.setOnTouchListener(new SpectrumFrequencySwipe(mainViewModel,
                waterfallView, columnarView, rulerFrequencyView));

        listener.annotationChanges.observe(owner, changed -> waterfallView.updateHistory());
        StateFlows.observe(owner, mainViewModel.markMessages, this::renderMarkMessages);
        listener.spectra.observe(owner, this::drawSpectrum);
        // With reception stopped no new frame comes: draw the last one again once laid out.
        post(() -> drawSpectrum(listener.spectra.getValue()));
    }

    private void renderMarkMessages(boolean on) {
        waterfallView.setMarkMessages(on);
        controlShowMessageSwitch.setChecked(on);
        controlShowMessageSwitch.setText(on ? R.string.markMessage : R.string.unMarkMessage);
    }

    private void drawSpectrum(SpectrumListener.Frame frame) {
        if (frame == null) return;
        rulerFrequencyView.setSpanHz(frame.spanHz);
        columnarView.setWaveData(frame);
        waterfallView.updateHistory();
    }

    public void stop() {
        waterfallView.setSpectrumSource(null);
    }
}
