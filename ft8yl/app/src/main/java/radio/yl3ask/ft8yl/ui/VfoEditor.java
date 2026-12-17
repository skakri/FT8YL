package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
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
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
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
    private static final long TIMEOUT_MS = 30000;
    /** Chips (mode, AGC, gain) sit lower than the 48dp dial rows, which are tuned with a finger. */
    static final int CHIP_HEIGHT_DP = 36;
    private final MainViewModel model;
    private final ShelfColors colors;
    private final LinearLayout panel;
    private final java.util.function.Consumer<Boolean> visibilityChanged;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::hide;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!shown) return;
            if (!touching && !editing) model.refreshRadioPanel();
            handler.postDelayed(this, 2000);
        }
    };
    private boolean shown, touching, editing;
    private android.app.Dialog dialog;
    private RadioPopover popover;
    private final LifecycleOwner owner;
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

    public VfoEditor(MainViewModel model, LinearLayout panel, LifecycleOwner owner,
                     java.util.function.Consumer<Boolean> visibilityChanged) {
        this.model = model;
        this.panel = panel;
        this.owner = owner;
        this.colors = new ShelfColors(panel);
        this.visibilityChanged = visibilityChanged;
        StateFlows.observe(owner, model.radioPanel, state -> render(false));
        StateFlows.observe(owner, model.spectrumDialPreview, ignored -> render(false));
        StateFlows.observe(owner, model.receiveControls, state -> render(false));
        StateFlows.observe(owner, model.bands.getStates(), state -> render(true));
        model.ft4Mode.observe(owner, ft4 -> render(true));
        model.phoneMode.observe(owner, phone -> render(true));
        model.ft8TransmitSignal.mutableIsTransmitting.observe(owner, active -> render(true));
    }

    public void show() {
        if (shown) return;
        shown = true;
        visibilityChanged.accept(true);
        model.refreshRadioPanel();
        model.refreshReceiveControls();
        render(true);
        resetTimeout();
        handler.postDelayed(refresh, 2000);
    }

    public void hide() {
        if (!shown) return;
        if (touching) model.endSpectrumDialGesture();
        shown = touching = editing = false;
        selectedPanel = null;
        waterfallDrag = null;
        handler.removeCallbacksAndMessages(null);
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (popover != null) {
            popover.dismiss();
            popover = null;
        }
        panel.removeAllViews();
        rxDial = txDial = null;
        visibilityChanged.accept(false);
    }

    public boolean isShown() { return shown; }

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
        if (shown && !touching && !editing) handler.postDelayed(expire, TIMEOUT_MS);
    }

    private void render(boolean force) {
        if (!shown || touching || editing) return;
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
        if (split && (automatic || tx <= 0)) {
            TextView[] status = new TextView[1];
            status[0] = button(panel.getContext().getString(automatic ? R.string.radio_center
                    : R.string.radio_setup), idle, () -> showPopover(automatic ? new TransmitPopover(status[0], model, owner, surface())
                    : new SplitPopover(status[0], model, owner, surface())));
            LinearLayout row = new LinearLayout(panel.getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(dp(12), 0, dp(12), 0);
            TextView title = text();
            title.setText("TX");
            title.setTextColor(colors.secondary);
            title.setTextSize(12);
            title.setMinimumWidth(dp(54));
            row.addView(title);
            row.addView(status[0]);
            panel.addView(row);
            txDial = null;
        } else txDial = split ? addDial("TX", tx, snapshot, true, idle) : null;

        tuningHint = text();
        tuningHint.setTextColor(colors.secondary);
        tuningHint.setTextSize(12);
        tuningHint.setPaddingRelative(dp(12), dp(2), dp(12), dp(10));
        panel.addView(tuningHint);
        if (selectedPanel != null) displaySelectedDial(selectedTx ? tx : rx);
        else if (!connected) tuningHint.setText(R.string.spectrum_vfo_connect);
        else if (!idle) tuningHint.setText(R.string.spectrum_vfo_transmitting);
        else if (state != null && state.split == RadioController.Split.ON && state.txVfo == 0)
            tuningHint.setText(R.string.radio_route_hint);
        else if ((state == null && snapshot.nativeNetwork)
                || (state != null && state.split == RadioController.Split.UNKNOWN)) {
            tuningHint.setText(R.string.spectrum_vfo_split_unknown);
        } else tuningHint.setText(OperatingChips.idleHint(waterfallVisible, operating.phoneMode,
                operating.phoneMode && operating.receiveSpectrum.sideband == 0));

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
            identity.setOnClickListener(v -> showPopover(new TransmitPopover(identity, model, owner, surface())));
        }
        row.addView(identity);
        row.addView(dial, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton keyboard = icon(R.drawable.lucide_keyboard,
                tx ? R.string.spectrum_vfo_edit_tx : R.string.spectrum_vfo_edit_rx,
                () -> edit(snapshot, tx, hz));
        if (!enabled) keyboard.setVisibility(View.INVISIBLE);
        row.addView(keyboard, new LinearLayout.LayoutParams(dp(48), dp(48)));
        panel.addView(row);
        if (enabled) {
            dial.setOnClickListener(view -> edit(snapshot, tx, hz));
            dial.setOnTouchListener(new DigitDrag(snapshot, tx, hz, dial));
        }
        return dial;
    }

    /** Selected RF digits own horizontal waterfall swipes until cleared or timed out. */
    public boolean onWaterfallTouch(View view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            waterfallDrag = null;
            radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot = model.radioPanel.getValue();
            if (!shown || selectedPanel == null) return false;
            // Do not fall through to audio-offset tuning during a route change.
            if (editing || snapshot == null || !snapshot.sameRoute(selectedPanel)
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

    private void edit(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState snapshot, boolean tx, long hz) {
        EditText input = new EditText(panel.getContext());
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(hz > 0 ? DialFrequency.format(hz) : "");
        input.selectAll();
        AlertDialog editor = new AlertDialog.Builder(panel.getContext())
                .setTitle(tx ? "TX frequency (MHz)" : "RX frequency (MHz)").setView(input)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton("Apply", null).create();
        showDialog(editor);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                model.requestSpectrumDial(snapshot, tx, DialFrequency.parse(input.getText().toString()));
                editor.dismiss();
            } catch (IllegalArgumentException | ArithmeticException error) {
                input.setError("Enter a positive frequency with up to six decimal places");
            }
        });
    }

    /** Operating mode, band and radio setup first, then the radio's receive controls when it reports them. */
    private void addChips(RadioController.State state, radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls,
                          boolean split, boolean idle) {
        LinearLayout row = new LinearLayout(panel.getContext());
        row.setPaddingRelative(dp(12), 0, dp(12), dp(8));
        RadioState operating = RadioState.current();
        boolean quiet = !model.isTransmitAudioActive();
        row.addView(button(OperatingChips.modeLabel(operating.phoneMode, operating.isFT4), quiet,
                () -> showDialog(OperatingChips.modeDialog(panel.getContext(), model))));
        row.addView(button(OperatingChips.bandLabel(model.bands.getCurrent()), quiet,
                () -> showDialog(OperatingChips.bandDialog(panel.getContext(), model))));
        TextView[] setup = new TextView[1];
        setup[0] = button(OperatingChips.setupLabel(split), true,
                () -> showPopover(new SplitPopover(setup[0], model, owner, surface())));
        row.addView(setup[0]);
        if (state != null && controls != null) addReceiverControls(row, controls, idle);
        android.widget.HorizontalScrollView scrolling = new android.widget.HorizontalScrollView(panel.getContext());
        scrolling.addView(row);
        panel.addView(scrolling);
    }

    private void addReceiverControls(LinearLayout row, radio.yl3ask.ft8yl.RadioPanelController.ReceiveControls controls, boolean idle) {
        if (!controls.modes.isEmpty()) row.addView(button(shownMode, idle, () -> {
            String[] labels = controls.modes.stream().map(mode -> receiveModeLabel(mode, model.hardwareReceiveMode(mode))).toArray(String[]::new);
            showDialog(new AlertDialog.Builder(panel.getContext()).setTitle("Receive mode")
                    .setItems(labels, (d, i) -> model.requestReceiveMode(controls.modes.get(i))).create());
        }));
        if (controls.agcValue >= 0) {
            String current = Integer.toString((int) controls.agcValue);
            String[] labels = new String[controls.agc.size()];
            String currentLabel = agcName((int) controls.agcValue);
            for (int i = 0; i < labels.length; i++) {
                String option = controls.agc.get(i);
                int equals = option.indexOf('=');
                labels[i] = option.substring(equals + 1);
                if (option.startsWith(current + "=")) currentLabel = labels[i];
            }
            row.addView(button("AGC " + currentLabel, idle && labels.length > 0,
                    () -> showDialog(new AlertDialog.Builder(panel.getContext()).setTitle("AGC")
                            .setItems(labels, (d, i) -> model.requestReceiveLevel(false,
                                    Integer.parseInt(controls.agc.get(i).split("=", 2)[0]))).create())));
        }
        if (controls.gain >= 0) row.addView(button("RF gain " + Math.round(100 * controls.gain) + "%",
                idle && controls.setGain, () -> {
                    SeekBar gain = new SeekBar(panel.getContext());
                    gain.setMax(100);
                    gain.setProgress((int) Math.round(100 * controls.gain));
                    showDialog(new AlertDialog.Builder(panel.getContext()).setTitle("RX RF gain").setView(gain)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton("Apply", (d, i) -> model.requestReceiveLevel(true, gain.getProgress() / 100.0))
                            .create());
                }));
    }

    private int surface() {
        android.graphics.drawable.Drawable background = panel.getBackground();
        return background instanceof android.graphics.drawable.ColorDrawable
                ? ((android.graphics.drawable.ColorDrawable) background).getColor() : colors.action;
    }

    private void showPopover(RadioPopover next) {
        editing = true;
        resetTimeout();
        popover = next;
        next.setOnDismissListener(() -> {
            popover = null;
            editing = false;
            render(true);
            resetTimeout();
        });
        next.show();
    }

    private void showDialog(android.app.Dialog next) {
        editing = true;
        resetTimeout();
        dialog = next;
        next.setOnDismissListener(d -> {
            dialog = null;
            editing = false;
            render(true);
            resetTimeout();
        });
        next.show();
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
        button.setImageTintList(ColorStateList.valueOf(colors.secondary));
        button.setContentDescription(panel.getContext().getString(label));
        button.setBackground(ripple(Color.TRANSPARENT));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private TextView button(String value, boolean enabled, Runnable action) {
        TextView button = text();
        button.setText(value);
        button.setTextSize(12);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(CHIP_HEIGHT_DP));
        button.setMinimumHeight(dp(CHIP_HEIGHT_DP));
        button.setPaddingRelative(dp(10), 0, dp(10), 0);
        if (enabled) {
            button.setBackground(ripple(colors.action));
            button.setFocusable(true);
            button.setOnClickListener(v -> action.run());
        } else {
            button.setTextColor(colors.secondary);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(dp(6));
        button.setLayoutParams(params);
        return button;
    }

    private RippleDrawable ripple(int color) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(color);
        content.setCornerRadius(dp(6));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(6));
        return new RippleDrawable(ColorStateList.valueOf(colors.selected), content, mask);
    }
}
