package radio.yl3ask.ft8yl.ui;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.Observer;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.database.OperationBand;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;

import java.util.ArrayList;
import java.util.function.LongConsumer;

public final class FreqDialog extends Dialog {
    private final MainViewModel model;
    private LinearLayout controls;
    private Observer<MainViewModel.RadioPanelState> observer;
    private final android.os.Handler refresh = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!isShowing()) return;
            model.refreshRadioPanel();
            refresh.postDelayed(this, 2000);
        }
    };

    public FreqDialog(Context context, MainViewModel model) {
        super(context);
        this.model = model;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Radio");
        ScrollView scroll = new ScrollView(getContext());
        controls = new LinearLayout(getContext());
        controls.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * getContext().getResources().getDisplayMetrics().density);
        controls.setPadding(padding, padding, padding, padding);
        scroll.addView(controls);
        setContentView(scroll);
    }

    @Override protected void onStart() {
        super.onStart();
        observer = this::render;
        render(model.radioPanel.getValue());
        model.radioPanel.observeForever(observer);
        model.refreshRadioPanel();
        refresh.postDelayed(poll, 2000);
        getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override protected void onStop() {
        refresh.removeCallbacks(poll);
        model.radioPanel.removeObserver(observer);
        super.onStop();
    }

    private void render(MainViewModel.RadioPanelState panel) {
        controls.removeAllViews();
        RadioController.State state = panel == null ? null : panel.radio;
        boolean idle = !model.ft8TransmitSignal.isTransmitAudioActive();
        long rx = state == null ? GeneralVariables.band : state.rxHz;
        label("RX  " + (state == null ? "" : name(state.rxVfo)) + formatDial(rx)
                + (state == null || state.rxMode.isEmpty() ? "" : "  " + state.rxMode));
        button("RX dial", idle, () -> enterDial("RX dial (Hz)", rx, model::requestReceiveDial));
        button("Frequency presets", idle, this::showPresets);
        if (state == null) {
            if (panel != null && panel.nativeNetwork) {
                label("Split readback unavailable");
                button("Confirm simplex", idle, () -> new AlertDialog.Builder(getContext())
                        .setMessage("Confirm that split is off on the radio for this connection.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Confirm simplex", (dialog, which) -> model.confirmNetworkSimplex()).show());
            }
            return;
        }
        label("Split  " + (state.split == RadioController.Split.UNKNOWN ? "Unavailable"
                : state.split == RadioController.Split.ON ? "On" : "Off"));
        if (state.split == RadioController.Split.ON) {
            label("TX  " + name(state.rxVfo == 0 ? 0 : state.txVfo)
                    + (state.txHz == 0 ? "Dial unavailable" : formatDial(state.txHz))
                    + (state.txMode.isEmpty() ? "" : "  " + state.txMode));
            if (state.rxVfo == 0) label("VFO labels unavailable");
            boolean fixed = panel.policy == RadioController.Policy.FIXED_DIAL;
            long reference = fixed ? state.txHz : state.rxHz;
            label(fixed ? "Audio offset from TX dial" : "Audio offset from RX dial");
            if (reference > 0) label("TX RF  " + formatDial(
                    reference + Math.round(GeneralVariables.getBaseFrequency())));
            button(fixed ? "TX policy  Fixed dial" : "TX policy  Center tone", idle,
                    () -> new AlertDialog.Builder(getContext()).setTitle("TX policy")
                            .setSingleChoiceItems(new String[] {"Fixed dial", "Center tone"}, fixed ? 0 : 1,
                                    (dialog, which) -> {
                                        model.setTxPolicy(RadioController.Policy.values()[which]);
                                        dialog.dismiss();
                                    }).show());
            button("TX dial", idle && fixed && state.txHz > 0,
                    () -> enterDial("TX dial (Hz)", state.txHz, model::requestTransmitDial));
        }
        button("Set USB mode", idle, model::configureRadioUsbMode);
        if (panel.vfos.length > 0) button("Select RX VFO", idle,
                () -> chooseVfo("RX VFO", panel.vfos, model::selectReceiveVfo));
        if (panel.canSetSplit && state.split != RadioController.Split.UNKNOWN) {
            if (state.split == RadioController.Split.ON) button("Turn split off", idle,
                    () -> model.requestSplit(false, state.rxVfo));
            long[] targets = java.util.Arrays.stream(panel.vfos).filter(vfo -> vfo != state.rxVfo).toArray();
            if (targets.length > 0) button(state.split == RadioController.Split.ON ? "Select TX VFO" : "Turn split on",
                    idle, () -> chooseVfo("TX VFO", targets, vfo -> model.requestSplit(true, vfo)));
        }
    }

    private String formatDial(long hz) {
        return String.format(java.util.Locale.ROOT, "%d.%06d MHz", hz / 1000000, hz % 1000000);
    }

    private String name(long vfo) { return vfo == 0 ? "" : HamlibRig.vfoName(vfo) + "  "; }

    private void label(String text) {
        TextView view = new TextView(getContext());
        view.setText(text);
        controls.addView(view);
    }

    private void button(String text, boolean enabled, Runnable action) {
        Button view = new Button(getContext());
        view.setText(text);
        view.setEnabled(enabled);
        view.setOnClickListener(v -> action.run());
        controls.addView(view);
    }

    private void chooseVfo(String title, long[] vfos, LongConsumer accept) {
        String[] names = java.util.Arrays.stream(vfos).mapToObj(HamlibRig::vfoName).toArray(String[]::new);
        new AlertDialog.Builder(getContext()).setTitle(title).setItems(names,
                (dialog, index) -> accept.accept(vfos[index])).show();
    }

    private void enterDial(String title, long dial, LongConsumer accept) {
        EditText input = new EditText(getContext());
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(Long.toString(dial));
        input.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(getContext()).setTitle(title).setView(input)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton("Apply", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                long hz = Long.parseLong(input.getText().toString());
                if (hz <= 0) throw new NumberFormatException();
                accept.accept(hz);
                dialog.dismiss();
            } catch (NumberFormatException error) {
                input.setError("Enter a positive frequency in Hz");
            }
        });
    }

    private void showPresets() {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Long> frequencies = new ArrayList<>();
        for (int i = 0; i < OperationBand.bandList.size(); i++) {
            labels.add(OperationBand.getBandInfo(i));
            frequencies.add(OperationBand.getBandFreq(i));
        }
        new AlertDialog.Builder(getContext()).setTitle("RX frequency presets")
                .setItems(labels.toArray(new String[0]), (dialog, index) -> model.requestReceiveDial(frequencies.get(index)))
                .show();
    }
}
