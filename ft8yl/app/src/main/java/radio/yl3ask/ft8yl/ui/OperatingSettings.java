package radio.yl3ask.ft8yl.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.annotation.StringRes;
import androidx.lifecycle.Observer;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.OperationBand;
import radio.yl3ask.ft8yl.databinding.OperatingSettingsBinding;

/**
 * FT8/FT4 operating settings: band, mode, decoding, transmit tone and timing, and automatic
 * calling. Opened as a side panel from the main screens' settings button while FT8 or FT4 is
 * selected; each change applies at once and is saved.
 */
public final class OperatingSettings {
    private final Activity activity;
    private final MainViewModel model;
    private final OperatingSettingsBinding ui;
    private BandsSpinnerAdapter bands;
    private int shownBand = -1;

    private OperatingSettings(Activity activity, MainViewModel model, OperatingSettingsBinding ui) {
        this.activity = activity;
        this.model = model;
        this.ui = ui;
    }

    /** Show the panel; the observers it adds end when it closes. */
    public static void open(Activity activity, MainViewModel model) {
        SettingsPanelDialog dialog = new SettingsPanelDialog(activity, R.string.settings_operating);
        OperatingSettingsBinding ui = OperatingSettingsBinding.inflate(activity.getLayoutInflater());
        dialog.setBody(ui.getRoot());
        OperatingSettings settings = new OperatingSettings(activity, model, ui);
        Runnable detach = settings.bind();
        dialog.setOnDismissListener(ignored -> detach.run());
        dialog.show();
    }

    private Runnable bind() {
        bindBand();
        bindMode();
        bindDecoding();
        bindTransmit();
        bindCalling();
        bindHelp();

        // The band list and selection follow mode changes and CAT tuning elsewhere.
        Observer<Integer> bandChange = this::showBand;
        Observer<Boolean> modeChange = ft4 -> {
            ui.ft4ft8ModeSpinner.setSelection(ft4 ? 0 : 1);
            showBands();
        };
        Observer<Integer> hidden = count -> {
            int shown = count == null ? 0 : count;
            ui.clearHiddenButton.setText(activity.getString(R.string.clear_hidden_stations, shown));
            ui.clearHiddenButton.setEnabled(shown > 0);
        };
        GeneralVariables.mutableBandChange.observeForever(bandChange);
        GeneralVariables.mutableIsFT4.observeForever(modeChange);
        GeneralVariables.mutableHiddenCount.observeForever(hidden);
        return () -> {
            GeneralVariables.mutableBandChange.removeObserver(bandChange);
            GeneralVariables.mutableIsFT4.removeObserver(modeChange);
            GeneralVariables.mutableHiddenCount.removeObserver(hidden);
        };
    }

    private void bindBand() {
        showBands();
    }

    /**
     * Rebuild the band list, which differs between FT8 and FT4, around the radio's dial (added if
     * unlisted). Only a band the user picks tunes the radio: a rebuilt list reports its first
     * entry and a restored selection reports the dial already in use.
     */
    private void showBands() {
        ui.operationBandSpinner.setOnItemSelectedListener(null);
        int current = OperationBand.getIndexByFreq(GeneralVariables.band, GeneralVariables.isFT4, true);
        GeneralVariables.bandListIndex = current;
        shownBand = current;
        BandsSpinnerAdapter adapter = new BandsSpinnerAdapter();
        bands = adapter;
        ui.operationBandSpinner.setAdapter(adapter);
        ui.operationBandSpinner.setSelection(current);
        ui.operationBandSpinner.setOnItemSelectedListener(selected(index -> {
            if (bands != adapter || index < 0 || index >= adapter.getCount()
                    || index == shownBand || index == GeneralVariables.bandListIndex) return;
            long frequency = OperationBand.getBandFreq(index);
            shownBand = index;
            if (frequency != GeneralVariables.band) model.requestReceiveDial(frequency);
        }));
        GeneralVariables.mutableBandChange.postValue(current);
    }

    /** Follow a dial change made elsewhere, such as CAT tuning, without sending it back. */
    private void showBand(Integer index) {
        if (index == null || index != GeneralVariables.bandListIndex || bands == null
                || index < 0 || index >= bands.getCount()) return;
        shownBand = index;
        bands.notifyDataSetChanged();
        ui.operationBandSpinner.setSelection(index);
    }

    private void bindMode() {
        ui.ft4ft8ModeSpinner.setAdapter(IntChoiceAdapter.resource(activity, R.array.ft4ft8_mode_str_array));
        ui.ft4ft8ModeSpinner.setSelection(GeneralVariables.isFT4 ? 0 : 1);
        ui.ft4ft8ModeSpinner.setOnItemSelectedListener(selected(position -> {
            boolean ft4 = position == 0;
            if (ft4 == GeneralVariables.isFT4) return;
            // Refused while transmitting: show the mode that stayed.
            model.setOperatingMode(false, ft4);
            if (ft4 != GeneralVariables.isFT4) ui.ft4ft8ModeSpinner.setSelection(GeneralVariables.isFT4 ? 0 : 1);
        }));

        ui.messageModeRadioGroup.check(GeneralVariables.simpleCallItemMode
                ? ui.msgSimpleRadioButton.getId() : ui.msgStandardRadioButton.getId());
        View.OnClickListener messageMode = view -> {
            GeneralVariables.simpleCallItemMode = view == ui.msgSimpleRadioButton;
            save("msgMode", GeneralVariables.simpleCallItemMode ? "1" : "0");
        };
        ui.msgStandardRadioButton.setOnClickListener(messageMode);
        ui.msgSimpleRadioButton.setOnClickListener(messageMode);
    }

    private void bindDecoding() {
        IntChoiceAdapter depth = IntChoiceAdapter.resource(activity, R.array.decode_mode_str_array);
        choice(ui.decodeModeSpinner, depth, depth.getPosition(GeneralVariables.deepDecodeMode),
                depth::getValue, () -> GeneralVariables.deepDecodeMode,
                value -> GeneralVariables.deepDecodeMode = value, "deepMode");
    }

    private void bindTransmit() {
        ui.inputFreqEditor.setText(GeneralVariables.getBaseFrequencyStr());
        ui.inputFreqEditor.setEnabled(!GeneralVariables.synFrequency);
        ui.inputFreqEditor.addTextChangedListener(afterChange(this::saveTone));
        ui.synFrequencySwitch.setChecked(GeneralVariables.synFrequency);
        ui.synFrequencySwitch.setOnCheckedChangeListener((button, follow) -> {
            GeneralVariables.synFrequency = follow;
            save("synFreq", follow ? "1" : "0");
            // Leaving it on returns to the tone in the box.
            if (!follow) saveTone(ui.inputFreqEditor.getText().toString());
            ui.inputFreqEditor.setEnabled(!follow);
        });

        ui.inputTransDelayEdit.setText(GeneralVariables.getTransmitDelayStr());
        ui.inputTransDelayEdit.addTextChangedListener(afterChange(text -> {
            int delay = text.matches("^\\d{1,4}$") ? Integer.parseInt(text) : 1000;
            GeneralVariables.transmitDelay = delay;
            save("transDelay", Integer.toString(delay));
        }));

        // 0-190 ms in 10 ms steps.
        choice(ui.pttDelayOffsetSpinner, IntChoiceAdapter.delays(activity), GeneralVariables.pttDelay / 10,
                index -> index * 10, () -> GeneralVariables.pttDelay,
                value -> GeneralVariables.pttDelay = value, "pttDelay");
        IntChoiceAdapter supervision = IntChoiceAdapter.supervision(activity);
        choice(ui.launchSupervisionSpinner, supervision, IntChoiceAdapter.supervisionPosition(GeneralVariables.launchSupervision),
                supervision::getValue, () -> GeneralVariables.launchSupervision,
                value -> GeneralVariables.launchSupervision = value, "launchSupervision");
        choice(ui.noResponseCountSpinner, IntChoiceAdapter.replyLimits(activity), GeneralVariables.noReplyLimit,
                index -> index, () -> GeneralVariables.noReplyLimit,
                value -> GeneralVariables.noReplyLimit = value, "noReplyLimit");
    }

    @SuppressLint("DefaultLocale")
    private void saveTone(String text) {
        float hz;
        try {
            hz = Math.max(100, Math.min(2900, Float.parseFloat(text)));
        } catch (NumberFormatException invalid) {
            hz = 1000;
        }
        save("freq", String.format("%.0f", hz));
        GeneralVariables.setBaseFrequency(hz);
    }

    private void bindCalling() {
        ui.followCQSwitch.setChecked(GeneralVariables.autoFollowCQ);
        ui.followCQSwitch.setOnCheckedChangeListener((button, follow) -> {
            GeneralVariables.autoFollowCQ = follow;
            save("callingAutoFollowCQ", follow ? "1" : "0");
        });
        IntChoiceAdapter order = IntChoiceAdapter.resource(activity, R.array.cq_order_opt_str_array);
        choice(ui.cqOrderOptSpinner, order, order.getPosition(GeneralVariables.autoFollowCQOrder),
                order::getValue, () -> GeneralVariables.autoFollowCQOrder,
                value -> GeneralVariables.autoFollowCQOrder = value, "cqOrderOpt");
        IntChoiceAdapter filter = IntChoiceAdapter.resource(activity, R.array.cq_filter_opt_str_array);
        choice(ui.cqFilterOptSpinner, filter, filter.getPosition(GeneralVariables.qsoFilterOpt),
                filter::getValue, () -> GeneralVariables.qsoFilterOpt,
                value -> GeneralVariables.qsoFilterOpt = value, "qsoFilterOpt");
        ui.clearHiddenButton.setOnClickListener(v -> GeneralVariables.clearHiddenCallsigns());

        ui.addFollowCallButton.setOnClickListener(v -> {
            String callsign = ui.addFollowCallEdit.getText().toString().trim().toUpperCase();
            if (callsign.isEmpty()) return;
            model.addFollowCallsign(callsign);
            ToastMessage.show(activity.getString(R.string.added_followcallsign, callsign));
            ui.addFollowCallEdit.setText("");
        });
        ui.excludedCallsignEdit.setText(GeneralVariables.getExcludeCallsigns());
        ui.excludedCallsignEdit.addTextChangedListener(afterChange(text -> {
            GeneralVariables.addExcludedCallsigns(text);
            save("excludedCallsigns", GeneralVariables.getExcludeCallsigns());
        }));
        ui.inputSotaMatEdit.setText(GeneralVariables.sotamat);
        ui.inputSotaMatEdit.addTextChangedListener(afterChange(text -> {
            GeneralVariables.sotamat = text.toUpperCase().trim();
            save("sotamat", GeneralVariables.sotamat);
        }));
    }

    private void bindHelp() {
        help(ui.operationHelpImageButton, R.string.rig_model_help);
        help(ui.messageModeeHelpImageButton, R.string.message_mode_help);
        help(ui.decodeModeHelpButton, R.string.deep_mode_help);
        help(ui.frequencyImageButton, R.string.frequency_help);
        help(ui.transDelayImageButton, R.string.transDelay_help);
        help(ui.pttDelayImageButton, R.string.pttdelay_help);
        help(ui.launchSupervisionImageButton, R.string.launch_supervision_help);
        help(ui.noResponseCountButton, R.string.no_response_help);
        help(ui.autoFollowCountButton, R.string.auto_follow_help);
        help(ui.addFollowCallImageHlpButton, R.string.add_follow_help);
        help(ui.excludedHelpButton, R.string.excludeCallsign_help);
        help(ui.sotaMatHelpImageButton, R.string.sota_mat_help);
    }

    private void help(View button, @StringRes int text) {
        button.setOnClickListener(v -> new HelpDialog(activity, activity, activity.getString(text), true).show());
    }

    /**
     * A spinner whose position maps to a saved number. The first selection Android reports after
     * the adapter is set matches the saved value and writes nothing.
     */
    private void choice(Spinner spinner, android.widget.SpinnerAdapter adapter, int position,
                        IntUnaryOperator valueAt, java.util.function.IntSupplier current,
                        IntConsumer apply, String key) {
        spinner.setAdapter(adapter);
        spinner.setSelection(position, false);
        spinner.setOnItemSelectedListener(selected(index -> {
            int value = valueAt.applyAsInt(index);
            if (value == current.getAsInt()) return;
            apply.accept(value);
            save(key, String.valueOf(value));
        }));
    }

    private static AdapterView.OnItemSelectedListener selected(IntConsumer onSelected) {
        return new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                onSelected.accept(position);
            }

            @Override public void onNothingSelected(AdapterView<?> parent) { }
        };
    }

    private static TextWatcher afterChange(Consumer<String> onChange) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) { onChange.accept(text.toString()); }
        };
    }

    private void save(String key, String value) {
        model.databaseOpr.writeConfig(key, value, null);
    }
}
