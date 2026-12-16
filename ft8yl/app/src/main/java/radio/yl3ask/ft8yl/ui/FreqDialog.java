package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.Observer;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.OperationBand;
import radio.yl3ask.ft8yl.databinding.RadioSettingsBinding;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;

import java.util.ArrayList;
import java.util.function.LongConsumer;

public final class FreqDialog extends SettingsPanelDialog {
    private final MainViewModel model;
    private final Observer<Boolean> txObserver = ignored -> render(modelPanel());
    private androidx.lifecycle.LiveData<Float> effectiveTone;
    private final android.os.Handler refresh = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!isShowing()) return;
            model.refreshRadioPanel();
            refresh.postDelayed(this, 2000);
        }
    };

    private final RadioSettingsBinding ui;
    private final Observer<Float> offsetObserver = ignored -> render(modelPanel());

    private radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState modelPanel() { return model.radioPanel.getValue(); }

    public FreqDialog(Context context, MainViewModel model) {
        super(context, R.string.settings_radio);
        this.model = model;
        ui = RadioSettingsBinding.inflate(getLayoutInflater());
        setBody(ui.getRoot());
        ui.presets.setOnClickListener(v -> showPresets());
        ui.confirmSimplex.setOnClickListener(v -> new AlertDialog.Builder(getContext())
                .setMessage("Confirm that split is off on the radio for this connection.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.radio_confirm, (dialog, which) -> model.confirmNetworkSimplex()).show());
        ui.refreshTx.setOnClickListener(v -> model.refreshSplitDial());
        ui.reapply.setOnClickListener(v -> model.requestReapplySettings());
    }

    @Override protected void onStart() {
        super.onStart();
        StateFlows.observe(this, model.radioPanel, this::render);
        GeneralVariables.mutableBaseFrequency.observe(this, offsetObserver);
        if (model.ft8TransmitSignal != null) {
            effectiveTone = model.ft8TransmitSignal.mutableTxFrequency;
            effectiveTone.observe(this, offsetObserver);
            model.ft8TransmitSignal.mutableIsTransmitting.observe(this, txObserver);
        }
        model.refreshRadioPanel();
        refresh.postDelayed(poll, 2000);
    }

    @Override protected void onStop() {
        refresh.removeCallbacks(poll);
        super.onStop();
    }

    private void visible(View view, boolean show) {
        view.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void enabled(View view, boolean enable) {
        view.setEnabled(enable);
        view.setAlpha(enable ? 1f : 0.5f);
    }

    private String text(int id) { return getContext().getString(id); }

    private void render(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState panel) {
        RadioController.State state = panel == null ? null : panel.radio;
        boolean idle = !model.isTransmitAudioActive();
        long rx = state == null ? RadioState.current().band : state.rxHz;
        String mode = state == null ? "" : model.selectedReceiveMode(state.rxMode);
        if ("PKTUSB".equals(mode)) mode = "USB-D";
        if ("PKTLSB".equals(mode)) mode = "LSB-D";
        ui.rxHeading.setText(text(R.string.radio_receive) + (mode.isEmpty() ? "" : ", " + mode));
        ui.rxDial.setText(formatDial(rx));
        enabled(ui.rxDial, idle);
        enabled(ui.presets, idle);
        ui.rxDial.setOnClickListener(v -> enterDial("RX dial (Hz)", rx, model::requestReceiveDial));
        visible(ui.confirmSimplex, state == null && panel != null && panel.nativeNetwork);
        enabled(ui.confirmSimplex, idle);
        visible(ui.splitControls, state != null);
        if (state == null) return;
        enabled(ui.reapply, idle);

        boolean rig = state.split == RadioController.Split.ON;
        boolean known = state.split != RadioController.Split.UNKNOWN;
        boolean fake = !rig && known && panel.policy == RadioController.Policy.FAKE_IT;
        boolean auto = panel.automaticDial();
        boolean canRoute = panel.canSetSplit && panel.vfos.size() >= 2;
        boolean needsPair = rig && state.txVfo == 0;
        boolean canDisable = idle && known && (!rig || panel.canSetSplit);
        if (known) ui.split.check(rig ? R.id.hardware : fake ? R.id.fakeIt : R.id.simplex);
        else ui.split.clearCheck();
        enabled(ui.simplex, canDisable);
        enabled(ui.fakeIt, canDisable);
        enabled(ui.hardware, idle && known && canRoute);
        ui.simplex.setOnClickListener(v -> {
            render(panel);
            model.requestSimplex(panel, false);
        });
        ui.fakeIt.setOnClickListener(v -> {
            render(panel);
            if (!fake) model.requestSimplex(panel, true);
        });
        ui.hardware.setOnClickListener(v -> {
            render(panel);
            if (!rig || needsPair) chooseRoute(panel, true);
        });

        visible(ui.route, rig ? canRoute : panel.vfos.size() > 0);
        enabled(ui.route, idle && known);
        if (rig) ui.route.setText(state.rxVfo == 0 || needsPair
                ? text(R.string.radio_choose_route) : pair(state.rxVfo, state.txVfo));
        else ui.route.setText(state.rxVfo == 0 ? "Choose RX VFO" : "RX VFO  " + name(state.rxVfo));
        ui.route.setOnClickListener(v -> chooseRoute(panel, rig));
        visible(ui.routeHint, !known || needsPair || fake);
        ui.routeHint.setText(!known ? R.string.radio_unknown : fake ? R.string.radio_fake_hint : R.string.radio_route_hint);

        visible(ui.policyHeading, rig || fake);
        ui.policyHeading.setText(fake ? R.string.radio_center : R.string.radio_tx_dial);
        visible(ui.policy, rig);
        ui.policy.check(auto ? R.id.center : R.id.fixed);
        enabled(ui.fixed, idle);
        enabled(ui.center, idle);
        ui.fixed.setOnClickListener(v -> {
            render(panel);
            if (auto) model.setTxPolicy(panel, RadioController.Policy.FIXED_DIAL);
        });
        ui.center.setOnClickListener(v -> {
            render(panel);
            if (!auto) model.setTxPolicy(panel, RadioController.Policy.CENTER_TONE);
        });

        boolean fixed = rig && !auto && !needsPair;
        boolean cached = panel.usesCachedTxDial();
        visible(ui.txDial, fixed && state.txHz > 0);
        enabled(ui.txDial, idle);
        ui.txDial.setText(formatDial(state.txHz));
        ui.txDial.setOnClickListener(v -> enterDial("TX dial (Hz)", state.txHz, model::requestTransmitDial));
        visible(ui.refreshTx, fixed && cached);
        enabled(ui.refreshTx, idle);
        Float tone = effectiveTone == null ? null : effectiveTone.getValue();
        int offset = Math.round(tone != null && tone > 0 ? tone : GeneralVariables.getBaseFrequency());
        long reference = auto ? rx : state.txHz;
        visible(ui.txSummary, fixed && state.txHz > 0);
        visible(ui.plannedRow, auto);
        visible(ui.toneRow, auto);
        if (auto) {
            long planned = RadioController.centeredDial(rx, offset);
            ui.planned.setText(formatDial(planned));
            ui.tone.setText(getContext().getString(R.string.radio_hz, rx + offset - planned));
        } else {
            ui.txSummary.setText((cached ? text(R.string.radio_cached) + ", " : "") + text(R.string.radio_fixed_hint));
        }
        visible(ui.rfRow, (auto || fixed) && reference > 0);
        ui.rf.setText(formatDial(reference + offset));
    }

    private String formatDial(long hz) {
        return String.format(java.util.Locale.ROOT, "%d.%06d MHz", hz / 1000000, hz % 1000000);
    }

    private String name(long vfo) {
        if (vfo == 0) return "—";
        String name = HamlibRig.vfoName(vfo);
        return "VFOA".equals(name) ? "A" : "VFOB".equals(name) ? "B" : name;
    }

    private String pair(long rx, long tx) { return "RX " + name(rx) + "   →   TX " + name(tx); }

    private void chooseRoute(radio.yl3ask.ft8yl.RadioPanelController.RadioPanelState panel, boolean split) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        for (long rx : panel.vfos) {
            if (!split) {
                labels.add("RX " + name(rx));
                actions.add(() -> model.requestVfoRoute(panel, rx, 0));
            } else for (long tx : panel.vfos) {
                if (rx == tx) continue;
                labels.add(pair(rx, tx));
                actions.add(() -> model.requestVfoRoute(panel, rx, tx));
            }
        }
        new AlertDialog.Builder(getContext()).setTitle(R.string.radio_route)
                .setItems(labels.toArray(new String[0]), (dialog, index) -> actions.get(index).run()).show();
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
        for (OperationBand.Band band : model.bands.getCurrent().rows) {
            labels.add(band.getBandInfo());
            frequencies.add(band.band);
        }
        new AlertDialog.Builder(getContext()).setTitle("RX frequency presets")
                .setItems(labels.toArray(new String[0]), (dialog, index) -> model.requestReceiveDial(frequencies.get(index)))
                .show();
    }
}
