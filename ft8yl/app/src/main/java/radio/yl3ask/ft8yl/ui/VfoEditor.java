package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.lifecycle.LifecycleOwner;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.radio.DialFrequency;
import radio.yl3ask.ft8yl.radio.RadioController;

/**
 * The VFO controls shown in the tab bar's shelf: RX and TX dials, digit tuning, and the radio's
 * receive controls. Spectrum routes waterfall drags here while it is shown.
 */
public final class VfoEditor {
    long timeoutMs = 30_000; // shorter in tests
    /** Chips (mode, AGC, gain) sit lower than the 48dp dial rows, which are tuned with a finger. */
    private final MainViewModel model;
    private final ShelfColors colors;
    private final LinearLayout panel;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!shown) return;
            if (!touching) {
                model.refreshRadioPanel(); // also while typing, to show where the radio is
                if (!typing) model.retryReceiveControls();
            }
            handler.postDelayed(this, 2000);
        }
    };
    private boolean shown, touching;
    /** A frequency is typed in its dial's place; the radio hears of it only once it is entered. */
    private boolean typing, typedTx;
    private radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState typedPanel;
    private EditText typedIn;
    private String opened, draft, refused;
    /** Which settings section is unfolded above the chips: none, split or the transmit dial. */
    private static final int NO_SECTION = 0, SPLIT_SECTION = 1, TRANSMIT_SECTION = 2, MODE_SECTION = 3,
            BAND_SECTION = 4, RX_MODE_SECTION = 5, AGC_SECTION = 6, GAIN_SECTION = 7, TX_LEVEL_SECTION = 8, DECODE_SECTION = 9;
    private int chipScrollX;
    private int section = NO_SECTION;
    private View sectionView;
    private boolean unfold;
    private RadioSections sections;
    private TextView rxDial, txDial, tuningHint;
    private radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState selectedPanel;
    private boolean selectedTx;
    private long selectedStep;
    private DialDrag waterfallDrag;
    private long shownRx, shownTx;
    private boolean shownSplit;
    private String shownMode = "";
    private radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls lastControls;
    private radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState lastPanel;

    /** {@code expire} closes the shelf when the controls are left alone. */
    public VfoEditor(MainViewModel model, LinearLayout panel, LifecycleOwner owner, Runnable expire) {
        this.model = model;
        this.panel = panel;
        this.colors = new ShelfColors(panel);
        this.expire = expire;
        StateFlows.observe(owner, model.radioPanel, state -> render(false));
        StateFlows.observe(owner, model.spectrumDialPreview, ignored -> render(false));
        StateFlows.observe(owner, model.receiveControls, state -> render(false));
        StateFlows.observe(owner, model.bands.getStates(), state -> render(true));
        model.ft4Mode.observe(owner, ft4 -> render(true));
        model.phoneMode.observe(owner, phone -> render(true));
        model.ft8TransmitSignal.mutableIsTransmitting.observe(owner, active -> render(true));
        StateFlows.observe(owner, radio.yl3ask.ft8yl.AppContext.settings().getVolume(), volume -> render(true));
        // The transmit section shows where the signal lands, which moves with the audio offset.
        androidx.lifecycle.Observer<Float> offset = hz -> { if (section == TRANSMIT_SECTION) render(true); };
        radio.yl3ask.ft8yl.GeneralVariables.mutableBaseFrequency.observe(owner, offset);
        model.ft8TransmitSignal.mutableTxFrequency.observe(owner, offset);
    }

    public void show() {
        resetTimeout(); // also when reopened while sliding shut
        if (shown) return;
        shown = true;
        model.refreshRadioPanel();
        model.refreshReceiveControls();
        render(true);
        resetTimeout();
        handler.postDelayed(refresh, 2000);
    }

    public void hide() {
        if (!shown) return;
        if (touching) model.endSpectrumDialGesture();
        if (typing) endTyping();
        shown = touching = false;
        selectedPanel = null;
        waterfallDrag = null;
        handler.removeCallbacksAndMessages(null);
        section = NO_SECTION;
        sectionView = null;
        chipScrollX = 0;
        panel.removeAllViews();
        rxDial = txDial = null;
    }

    public boolean isShown() { return shown; }

    /** Leaves the radio as it was; false when nothing was being typed. */
    public boolean cancelTyping() {
        if (!typing) return false;
        endTyping();
        render(true);
        resetTimeout();
        return true;
    }

    private void endTyping() {
        typing = false;
        typedIn = null;
        typedPanel = null;
        panel.clearFocus();
        panel.getContext().getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(panel.getWindowToken(), 0);
    }

    private void startTyping(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot, boolean tx, long hz) {
        if (typing) endTyping();
        typing = true;
        typedTx = tx;
        typedPanel = snapshot;
        opened = draft = hz > 0 ? DialFrequency.format(hz) : "";
        refused = null;
        selectedPanel = null;
        section = NO_SECTION;
        render(true);
        if (typedIn == null) { // the dial went away meanwhile
            cancelTyping();
            return;
        }
        TextFields.open(typedIn);
        resetTimeout();
    }

    /** Whether what is typed would still tune the VFO it was started for; ends typing and says so if not. */
    private boolean typedRouteHolds() {
        radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState now = model.radioPanel.getValue();
        if (now != null && now.hasRadio() && now.sameRoute(typedPanel) && !(typedTx && now.automaticDial())) return true;
        cancelTyping();
        ToastMessage.show("The radio's VFO or connection changed. Its frequency was not set.");
        return false;
    }

    private void showTypingHint() {
        RadioController.State state = model.radioPanel.getValue().radio;
        long hz = state == null ? RadioState.current().band : typedTx ? state.txHz : state.rxHz;
        boolean sending = model.isTransmitAudioActive();
        String hint = sending ? "Transmitting. Accept it once that ends" : refused != null ? refused
                : hz > 0 ? "MHz. Radio is on " + DialFrequency.format(hz) : "MHz";
        if (!hint.contentEquals(tuningHint.getText())) tuningHint.setText(hint);
        tuningHint.setTextColor(sending || refused != null ? colors.alert : colors.secondary);
    }

    /** Tunes the radio to what was typed. An empty or untouched field changes nothing. */
    private void enter() {
        if (!typing || !typedRouteHolds()) return;
        String text = draft.trim();
        if (!text.isEmpty() && !text.equals(opened)) {
            showTypingHint();
            if (model.isTransmitAudioActive()) return;
            long hz;
            try {
                hz = DialFrequency.parse(text);
            } catch (IllegalArgumentException | ArithmeticException error) {
                refused = "Type MHz, for example 14.074";
                showTypingHint();
                return;
            }
            model.requestSpectrumDial(model.radioPanel.getValue(), typedTx, hz);
        }
        cancelTyping();
    }

    private boolean waterfallVisible;

    /** Whether Spectrum's waterfall is on screen, so the hints can name its gestures. */
    public void setWaterfallVisible(boolean visible) {
        if (waterfallVisible == visible) return;
        waterfallVisible = visible;
        render(true);
    }

    /** A digit is selected: waterfall drags tune it, so touches there must not close the shelf. */
    public boolean ownsWaterfall() { return shown && selectedPanel != null; }

    private void resetTimeout() {
        handler.removeCallbacks(expire);
        if (shown && !touching && !typing) handler.postDelayed(expire, timeoutMs);
    }

    private void render(boolean force) {
        if (!shown || touching) return;
        if (typedIn != null) { // rebuilding would take the keyboard away
            if (typedRouteHolds()) showTypingHint();
            return;
        }
        radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot = model.radioPanel.getValue();
        radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls = model.receiveControls.getValue();
        RadioController.State state = snapshot == null ? null : snapshot.radio;
        String rxLabel = state == null ? "" : receiveModeLabel(model.selectedReceiveMode(state.rxMode), state.rxMode);
        boolean automatic = snapshot != null && snapshot.automaticDial();
        boolean split = automatic || (state != null && state.split == RadioController.Split.ON);
        if (selectedPanel != null && (snapshot == null || !snapshot.sameRoute(selectedPanel) || (selectedTx && (!split || automatic))))
            selectedPanel = null;
        RadioState operating = RadioState.current();
        long rx = state == null ? operating.band : state.rxHz;
        long tx = split ? state.txHz : 0;
        rx = model.spectrumTarget(snapshot, false, rx);
        if (split) tx = model.spectrumTarget(snapshot, true, tx);
        TextView selectedDial = selectedTx ? txDial : rxDial;
        boolean previewMatches = selectedPanel == null || selectedDial == null
                || selectedDial.getText().toString().equals(DialFrequency.format(selectedTx ? tx : rx) + " MHz");
        if (!force && (snapshot == null || lastPanel == null || snapshot.policy == lastPanel.policy) && previewMatches && shownMode.equals(rxLabel) && rxDial != null && shownRx == rx && shownTx == tx && shownSplit == split
                && (snapshot == lastPanel || snapshot != null && snapshot.sameSession(lastPanel))
                && lastControls == controls && (state == lastState || (state != null && lastState != null
                && state.sameState(lastState)))) return;
        shownMode = rxLabel;
        shownRx = rx;
        shownTx = tx;
        shownSplit = split;
        lastControls = controls;
        lastPanel = snapshot;
        lastState = state;
        panel.removeAllViews();
        boolean connected = snapshot != null && snapshot.hasRadio();
        boolean idle = !model.isTransmitAudioActive() && connected;
        rxDial = addDial("RX", rx, snapshot, false, idle);
        if (split) addDivider();
        if (split && automatic) {
            addAutoTx(snapshot, idle);
            txDial = null;
        } else if (split && tx <= 0) {
            TextView status = button(panel.getContext().getString(R.string.radio_setup), idle,
                    () -> toggleSection(SPLIT_SECTION));
            LinearLayout row = new LinearLayout(panel.getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(dp(12), 0, dp(12), 0);
            TextView title = text();
            title.setText("TX");
            title.setTextColor(colors.secondary);
            title.setTextSize(12);
            title.setMinimumWidth(dp(54));
            row.addView(title);
            row.addView(status);
            panel.addView(row);
            txDial = null;
        } else txDial = split ? addDial("TX", tx, snapshot, true, idle) : null;

        tuningHint = text();
        tuningHint.setTextColor(colors.secondary);
        tuningHint.setTextSize(12);
        tuningHint.setPaddingRelative(dp(12), dp(2), dp(12), dp(10));
        panel.addView(tuningHint);
        if (typedIn != null) {
            tuningHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            showTypingHint();
        } else if (selectedPanel != null) displaySelectedDial(selectedTx ? tx : rx);
        else if (!connected) tuningHint.setText(R.string.spectrum_vfo_connect);
        else if (!idle) tuningHint.setText(R.string.spectrum_vfo_transmitting);
        else if (state != null && state.split == RadioController.Split.ON && state.txVfo == 0)
            tuningHint.setText(R.string.radio_route_hint);
        else if ((state == null && snapshot.nativeNetwork)
                || (state != null && state.split == RadioController.Split.UNKNOWN)) {
            tuningHint.setText(R.string.spectrum_vfo_split_unknown);
        } else tuningHint.setText(OperatingChips.idleHint(waterfallVisible, operating.phoneMode,
                operating.phoneMode && operating.receiveSpectrum.sideband == 0));

        addSection(snapshot);
        addChips(state, controls, split, idle);
    }

    private RadioController.State lastState;

    private TextView addDial(String label, long hz, radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot,
                             boolean tx, boolean enabled) {
        LinearLayout row = new LinearLayout(panel.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(12), 0, dp(4), 0);
        row.setMinimumHeight(dp(48));
        TextView dial = text();
        dial.setText(hz > 0 ? formatDial(hz, 0) : panel.getContext().getString(R.string.spectrum_vfo_unavailable));
        dial.setTypeface(Typeface.MONOSPACE);
        dial.setTextSize(20);
        dial.setMaxLines(1);
        dial.setAutoSizeTextTypeUniformWithConfiguration(12, 23, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        dial.setPadding(0, dp(8), 0, dp(8));
        dial.setEnabled(enabled);
        dial.setContentDescription(label + " frequency " + dial.getText());
        LinearLayout identity = dialIdentity(label, hz, snapshot, tx, enabled);
        row.addView(identity);
        if (typing && typedTx == tx) {
            addTyping(row);
            panel.addView(row);
            return dial;
        }
        row.addView(dial, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton keyboard = icon(R.drawable.icon_keyboard,
                tx ? R.string.spectrum_vfo_edit_tx : R.string.spectrum_vfo_edit_rx,
                () -> startTyping(snapshot, tx, hz));
        if (!enabled) keyboard.setVisibility(View.INVISIBLE);
        row.addView(keyboard, new LinearLayout.LayoutParams(dp(48), dp(48)));
        panel.addView(row);
        if (enabled) {
            dial.setOnClickListener(view -> startTyping(snapshot, tx, hz));
            if (!typing) dial.setOnTouchListener(new DigitDrag(snapshot, tx, hz, dial));
        }
        return dial;
    }

    /** The field in the dial's place, a tick, as number keyboards may lack Enter, and a cross. */
    private void addTyping(LinearLayout row) {
        com.google.android.material.textfield.TextInputLayout box = TextFields.inPlace(panel.getContext(), colors,
                null, 20, draft, text -> {
                    draft = text;
                    refused = null;
                    if (typedIn != null && typedRouteHolds()) showTypingHint();
                }, this::enter);
        typedIn = box.getEditText();
        typedIn.setContentDescription(panel.getContext().getString(
                typedTx ? R.string.spectrum_vfo_edit_tx : R.string.spectrum_vfo_edit_rx));
        TextFields.numeric(typedIn, true);
        row.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(icon(R.drawable.icon_accept, R.string.typing_accept, this::enter),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        row.addView(icon(R.drawable.icon_close, R.string.cancel, this::cancelTyping),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    /** Selected RF digits own horizontal waterfall swipes until cleared or timed out. */
    public boolean onWaterfallTouch(View view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            waterfallDrag = null;
            radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot = model.radioPanel.getValue();
            if (!shown || selectedPanel == null) return false;
            // Do not fall through to audio-offset tuning during a route change.
            if (snapshot == null || !snapshot.sameRoute(selectedPanel)
                    || model.isTransmitAudioActive()) return true;
            RadioController.State radio = snapshot.radio;
            RadioState operating = RadioState.current();
            long hz = selectedTx ? radio.txHz : radio == null ? operating.band : radio.rxHz;
            hz = model.spectrumTarget(snapshot, selectedTx, hz);
            if (hz <= 0 || view.getWidth() <= 0) return false;
            // Audio-only modes tune the dial directly: no unique RF offset exists.
            waterfallDrag = new DialDrag(snapshot, selectedTx, hz, selectedStep, event.getX(),
                    selectedTx ? -1 : operating.receiveSpectrum.sideband, view.getWidth(), operating);
            touching = true;
            model.beginSpectrumDialGesture();
            resetTimeout();
            return true;
        }
        if (waterfallDrag == null) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            waterfallDrag.slide(event.getX() - waterfallDrag.start,
                    ViewConfiguration.get(view.getContext()).getScaledTouchSlop());
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            boolean clear = action == MotionEvent.ACTION_UP && !waterfallDrag.moved;
            waterfallDrag = null;
            touching = false;
            model.endSpectrumDialGesture();
            if (clear) {
                selectedPanel = null;
            }
            render(clear);
            resetTimeout();
        }
        return true;
    }

    private final class DigitDrag implements View.OnTouchListener {
        private final radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot;
        private final boolean tx;
        private final long hz;
        private final TextView dial;
        private DialDrag drag;

        DigitDrag(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot, boolean tx, long hz, TextView dial) {
            this.snapshot = snapshot;
            this.tx = tx;
            this.hz = hz;
            this.dial = dial;
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (dial.getLayout() == null) return false;
                long startHz = model.spectrumTarget(snapshot, tx, hz);
                String digits = DialFrequency.format(startHz);
                float x = event.getX() - dial.getTotalPaddingLeft();
                int digit = 0;
                while (digit < digits.length() && x >= dial.getLayout().getPrimaryHorizontal(digit + 1)) digit++;
                if (digit < digits.length() && digits.charAt(digit) == '.') digit++;
                long step = DialFrequency.stepForDigit(digits, digit);
                if (step == 0) return false;
                if (selectedPanel != null && selectedTx != tx) {
                    TextView prior = selectedTx ? txDial : rxDial;
                    if (prior != null) prior.setText(formatDial(selectedTx ? shownTx : shownRx, 0));
                }
                selectedPanel = snapshot;
                selectedTx = tx;
                selectedStep = step;
                drag = new DialDrag(snapshot, tx, startHz, step, event.getY(), 0, 0, RadioState.current());
                touching = true;
                model.beginSpectrumDialGesture();
                resetTimeout();
                displaySelectedDial(startHz);
                return true;
            }
            if (drag == null) return false;
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
                drag.slide(drag.start - event.getY(),
                        ViewConfiguration.get(view.getContext()).getScaledTouchSlop());
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                drag = null;
                touching = false;
                model.endSpectrumDialGesture();
                render(false);
                resetTimeout();
            }
            return true;
        }
    }

    private final class DialDrag {
        final radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot;
        final boolean tx;
        final long hz, step;
        final float start;
        final int waterfallSideband, width, spanHz;
        long requested;
        boolean moved;

        DialDrag(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot, boolean tx, long hz, long step, float start,
                 int waterfallSideband, int width, RadioState operating) {
            this.width = width;
            this.spanHz = operating.receiveSpectrum.spanHz(operating.phoneMode);
            this.snapshot = snapshot;
            this.tx = tx;
            this.hz = hz;
            this.step = step;
            this.start = start;
            this.waterfallSideband = waterfallSideband;
            requested = hz;
        }

        void slide(float delta, int slop) {
            moved |= Math.abs(delta) >= slop;
            if (!moved) return;
            long target = width == 0 ? DialFrequency.adjust(hz, step, (int) (delta / dp(20)))
                    : DialFrequency.tuneWaterfall(hz, delta, width, spanHz, waterfallSideband);
            if (target != requested) {
                requested = target;
                displaySelectedDial(target);
                model.requestSpectrumDial(snapshot, tx, target);
            }
        }
    }

    private void displaySelectedDial(long hz) {
        TextView dial = selectedTx ? txDial : rxDial;
        if (dial == null || hz <= 0) return;
        dial.setText(formatDial(hz, selectedStep));
        if (tuningHint != null) {
            String step = selectedStep >= 1_000_000 ? (selectedStep / 1_000_000) + " MHz"
                    : selectedStep >= 1000 ? (selectedStep / 1000) + " kHz" : selectedStep + " Hz";
            tuningHint.setTextColor(colors.accent);
            tuningHint.setText(panel.getContext().getString(OperatingChips.stepHint(waterfallVisible), selectedTx ? "TX" : "RX", step));
        }
    }

    /** The dial's label column: RX or TX with its VFO, and the mode beneath. The TX one opens the TX dial section. */
    private LinearLayout dialIdentity(String label, long hz, radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot,
                                      boolean tx, boolean enabled) {
        RadioController.State state = snapshot == null ? null : snapshot.radio;
        long vfo = state == null ? 0 : tx && state.rxVfo != 0 ? state.txVfo : tx ? 0 : state.rxVfo;
        String mode = state == null ? "" : tx ? state.txMode : state.rxMode;
        if (tx && hz > 0 && snapshot != null && snapshot.usesCachedTxDial()) mode = "Cached";
        LinearLayout identity = new LinearLayout(panel.getContext());
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setMinimumWidth(dp(46));
        TextView title = text();
        title.setText(label + (vfo > 0 ? " " + radio.yl3ask.ft8yl.hamlib.HamlibRig.vfoName(vfo) : ""));
        title.setTextColor(tx ? colors.secondary : colors.accent);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextSize(12);
        identity.addView(title);
        if (!mode.isEmpty()) {
            TextView detail = text();
            detail.setText(tx ? modeName(mode) : shownMode);
            detail.setTextSize(11);
            detail.setTextColor(colors.secondary);
            identity.addView(detail);
        }
        identity.setPaddingRelative(dp(4), dp(4), dp(8), dp(4));
        if (tx && enabled) {
            // The fixed TX dial's label opens how the transmit dial is set.
            identity.setBackground(ripple(android.graphics.Color.TRANSPARENT));
            identity.setContentDescription(panel.getContext().getString(R.string.radio_tx_dial));
            identity.setOnClickListener(v -> toggleSection(TRANSMIT_SECTION));
        }
        return identity;
    }

    /** The TX row when the app sets the TX dial: reads like a dial, and opens the TX dial section. */
    private void addAutoTx(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot, boolean idle) {
        LinearLayout row = new LinearLayout(panel.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(12), 0, dp(4), 0);
        row.setMinimumHeight(dp(48));
        row.addView(dialIdentity("TX", 0, snapshot, true, idle));
        String auto = "Auto";
        SpannableString value = new SpannableString(auto + " center tone");
        value.setSpan(new RelativeSizeSpan(0.66f), auto.length(), value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        value.setSpan(new ForegroundColorSpan(colors.secondary), auto.length(), value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView dial = text();
        dial.setText(value);
        dial.setTypeface(Typeface.MONOSPACE);
        dial.setTextSize(20);
        dial.setPadding(0, dp(8), 0, dp(8));
        row.addView(dial, new LinearLayout.LayoutParams(0, -2, 1));
        if (idle) {
            row.setBackground(ripple(Color.TRANSPARENT));
            row.setContentDescription(panel.getContext().getString(R.string.radio_tx_dial) + ", "
                    + panel.getContext().getString(R.string.radio_center));
            row.setOnClickListener(v -> toggleSection(TRANSMIT_SECTION));
        }
        panel.addView(row);
    }

    private SpannableString formatDial(long hz, long selectedStep) {
        String digits = DialFrequency.format(hz);
        SpannableString display = new SpannableString(digits + " MHz");
        display.setSpan(new RelativeSizeSpan(0.66f), digits.length(), display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        display.setSpan(new ForegroundColorSpan(colors.secondary), digits.length(), display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        for (int digit = 0; digit < digits.length(); digit++) {
            if (selectedStep > 0 && DialFrequency.stepForDigit(digits, digit) == selectedStep) {
                display.setSpan(new BackgroundColorSpan(colors.selected), digit, digit + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                display.setSpan(new ForegroundColorSpan(colors.accent), digit, digit + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                break;
            }
        }
        return display;
    }

    /** Operating mode, band and radio setup first, then the radio's receive controls when it reports them. */
    private void addChips(RadioController.State state, radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls,
                          boolean split, boolean idle) {
        LinearLayout row = new LinearLayout(panel.getContext());
        row.setPaddingRelative(dp(12), 0, dp(12), dp(8));
        RadioState operating = RadioState.current();
        boolean quiet = !model.isTransmitAudioActive();
        row.addView(sectionChip(OperatingChips.modeLabel(operating.phoneMode, operating.isFT4), quiet, MODE_SECTION));
        row.addView(sectionChip(OperatingChips.bandLabel(model.bands.getCurrent()), quiet, BAND_SECTION));
        row.addView(sectionChip("Decode \u25BE", true, DECODE_SECTION));
        row.addView(sectionChip(OperatingChips.setupLabel(split), true, SPLIT_SECTION));
        row.addView(sectionChip("TX level " + txLevel() + "%", true, TX_LEVEL_SECTION));
        if (state != null && controls != null) addReceiverControls(row, controls, idle);
        android.widget.HorizontalScrollView scrolling = new android.widget.HorizontalScrollView(panel.getContext());
        scrolling.setHorizontalScrollBarEnabled(false);
        scrolling.addView(row);
        panel.addView(scrolling);
        // Kept as it moves: a row replaced before its first frame has not been scrolled yet.
        scrolling.setOnScrollChangeListener((v, x, y, oldX, oldY) -> chipScrollX = x);
        int restore = chipScrollX;
        if (restore > 0) scrolling.post(() -> scrolling.scrollTo(restore, 0));
    }

    private TextView sectionChip(String label, boolean enabled, int which) {
        return ShelfChip.make(panel.getContext(), colors, label, enabled, section == which, () -> toggleSection(which));
    }

    private void addReceiverControls(LinearLayout row, radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls, boolean idle) {
        if (!controls.modes.isEmpty()) row.addView(sectionChip(shownMode, idle, RX_MODE_SECTION));
        if (controls.agcValue >= 0) {
            String current = agcName((int) controls.agcValue);
            int selected = agcSelected(controls);
            if (selected >= 0) current = agcLabels(controls).get(selected);
            row.addView(sectionChip("AGC " + current, idle && !controls.agc.isEmpty(), AGC_SECTION));
        }
        if (controls.gain >= 0) row.addView(sectionChip("RF gain " + Math.round(100 * controls.gain) + "%",
                idle && controls.setGain, GAIN_SECTION));
    }

    private static java.util.List<String> agcLabels(radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls) {
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (String option : controls.agc) labels.add(option.substring(option.indexOf('=') + 1));
        return labels;
    }

    private static int agcSelected(radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls) {
        String current = (int) controls.agcValue + "=";
        for (int i = 0; i < controls.agc.size(); i++) if (controls.agc.get(i).startsWith(current)) return i;
        return -1;
    }

    private void holdSlider(boolean held) {
        touching = held;
        if (held) handler.removeCallbacks(expire);
        else resetTimeout();
    }

    /** The saved transmit audio level in percent. */
    private static int txLevel() {
        return Math.round(radio.yl3ask.ft8yl.AppContext.settings().getCurrent().volume * 100f);
    }

    /** Applies a final choice from a section, then folds the section away. */
    private void pick(Runnable action) {
        action.run();
        toggleSection(section);
    }

    private void toggleSection(int which) {
        cancelTyping();
        resetTimeout();
        if (section == which && sectionView != null) {
            RadioSections.fold(sectionView, () -> {
                if (section != which) return;
                section = NO_SECTION;
                render(true);
            });
            return;
        }
        section = which;
        unfold = true;
        if (sections != null) sections.setBandFocus(null);
        render(true);
    }

    private View sectionContent(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot) {
        radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls = lastControls;
        boolean quiet = !model.isTransmitAudioActive();
        boolean idle = quiet && snapshot != null && snapshot.hasRadio();
        switch (section) {
            case SPLIT_SECTION: return sections.split(snapshot);
            case TRANSMIT_SECTION: return sections.transmit(snapshot);
            case MODE_SECTION: {
                RadioState operating = RadioState.current();
                return sections.choices(OperatingChips.getModes(), operating.phoneMode ? 2 : operating.isFT4 ? 1 : 0, quiet,
                        index -> pick(() -> model.setOperatingMode(index == 2, index == 1)));
            }
            case BAND_SECTION:
                return sections.band(model.bands.getCurrent(), quiet, hz -> pick(() -> model.requestReceiveDial(hz)));
            case RX_MODE_SECTION: {
                if (controls == null) break;
                java.util.List<String> labels = new java.util.ArrayList<>();
                int selected = -1;
                for (String mode : controls.modes) {
                    String label = receiveModeLabel(mode, model.hardwareReceiveMode(mode));
                    if (label.equals(shownMode)) selected = labels.size();
                    labels.add(label);
                }
                return sections.choices(labels, selected, idle,
                        index -> pick(() -> model.requestReceiveMode(controls.modes.get(index))));
            }
            case AGC_SECTION:
                if (controls == null) break;
                return sections.choices(agcLabels(controls), agcSelected(controls), idle,
                        index -> pick(() -> model.requestReceiveLevel(false,
                                Integer.parseInt(controls.agc.get(index).split("=", 2)[0]))));
            case GAIN_SECTION:
                if (controls == null) break;
                return sections.slider("RF gain", (int) Math.round(100 * controls.gain), idle && controls.setGain, false,
                        this::holdSlider, percent -> model.requestReceiveLevel(true, percent / 100.0));
            case DECODE_SECTION: {
                // How hard to decode, and how the Decode list shows messages.
                IntChoiceAdapter depth = IntChoiceAdapter.resource(panel.getContext(), R.array.decode_mode_str_array);
                java.util.List<String> depths = new java.util.ArrayList<>();
                for (int i = 0; i < depth.getCount(); i++) depths.add(depth.label(i));
                radio.yl3ask.ft8yl.settings.Settings saved = radio.yl3ask.ft8yl.AppContext.preferences();
                return sections.stack(
                        sections.choiceRow("Decode", R.string.deep_mode_help, depths,
                                depth.getPosition(saved.deepDecodeMode), true,
                                index -> radio.yl3ask.ft8yl.AppContext.settings().setDeepDecodeMode(depth.getValue(index))),
                        sections.choiceRow("List", R.string.message_mode_help, java.util.Arrays.asList(
                                        panel.getContext().getString(R.string.config_msg_std_mode),
                                        panel.getContext().getString(R.string.config_msg_simple_mode)),
                                saved.simpleCallItemMode ? 1 : 0, true,
                                index -> radio.yl3ask.ft8yl.AppContext.settings().setSimpleCallItemMode(index == 1)));
            }
            case TX_LEVEL_SECTION:
                // Saved as it moves, so the level can be set by ear during a transmission.
                return sections.slider("TX level", txLevel(), true, true, this::holdSlider,
                        radio.yl3ask.ft8yl.AppContext.settings()::setVolumePercent);
        }
        section = NO_SECTION;
        return null;
    }

    private void addSection(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot) {
        sectionView = null;
        if (section == NO_SECTION) return;
        if (sections == null) sections = new RadioSections(panel.getContext(), colors, model, this::resetTimeout,
                () -> { resetTimeout(); render(true); });
        sectionView = sectionContent(snapshot);
        if (sectionView == null) return;
        panel.addView(sectionView, new LinearLayout.LayoutParams(-1, unfold ? 0 : -2));
        if (unfold) {
            unfold = false;
            View opening = sectionView;
            panel.post(() -> RadioSections.unfold(opening));
        }
    }

    private String receiveModeLabel(String requested, String hardware) {
        return requested.equals(hardware) ? modeName(requested)
                : modeName(requested) + " → " + modeName(hardware);
    }

    private String modeName(String mode) {
        if ("PKTUSB".equals(mode)) return "USB-D";
        if ("PKTLSB".equals(mode)) return "LSB-D";
        return mode.isEmpty() ? "Mode" : mode;
    }

    private String agcName(int index) {
        String[] names = {"Off", "Superfast", "Fast", "Slow", "User", "Medium", "Auto", "Long", "On"};
        return index >= 0 && index < names.length ? names[index] : Integer.toString(index);
    }

    private int dp(int value) {
        return Math.round(panel.getResources().getDisplayMetrics().density * value);
    }

    private TextView text() {
        TextView view = new TextView(panel.getContext());
        view.setTextColor(colors.text);
        return view;
    }

    private void addDivider() {
        View divider = new View(panel.getContext());
        divider.setBackgroundColor(colors.divider);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMarginStart(dp(12));
        params.setMarginEnd(dp(12));
        panel.addView(divider, params);
    }

    private ImageButton icon(int drawable, int label, Runnable action) {
        ImageButton button = new ImageButton(panel.getContext());
        button.setImageResource(drawable);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        button.setContentDescription(panel.getContext().getString(label));
        button.setBackground(ripple(Color.TRANSPARENT));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private TextView button(String value, boolean enabled, Runnable action) {
        return ShelfChip.make(panel.getContext(), colors, value, enabled, false, action);
    }

    private RippleDrawable ripple(int color) {
        return ShelfChip.ripple(panel.getContext(), colors, color);
    }
}
