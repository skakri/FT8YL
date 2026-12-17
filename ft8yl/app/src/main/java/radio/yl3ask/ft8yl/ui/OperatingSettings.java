package radio.yl3ask.ft8yl.ui;


import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Spinner;

import androidx.annotation.StringRes;
import androidx.lifecycle.Observer;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.OperatingSettingsBinding;

/**
 * FT8/FT4 operating settings: decoding, transmit tone and timing, and automatic
 * calling. Opened as a side panel from the main screens' settings button while FT8 or FT4 is
 * selected; each change applies at once and is saved.
 */
public final class OperatingSettings {
    private final Activity activity;
    private final MainViewModel model;
    private final OperatingSettingsBinding ui;

    private OperatingSettings(Activity activity, MainViewModel model, OperatingSettingsBinding ui) {
        this.activity = activity;
        this.model = model;
        this.ui = ui;
    }

    /** Show the panel; the observers it adds end when it closes. */
    public static SettingsPanelDialog open(Activity activity, MainViewModel model) {
        SettingsPanelDialog dialog = new SettingsPanelDialog(activity, R.string.settings_operating);
        OperatingSettingsBinding ui = OperatingSettingsBinding.inflate(activity.getLayoutInflater());
        dialog.setBody(ui.getRoot());
        OperatingSettings settings = new OperatingSettings(activity, model, ui);
        settings.bind(dialog);
        dialog.show();
        return dialog;
    }

    private void bind(SettingsPanelDialog dialog) {
        bindMode();
        bindDecoding();
        bindTransmit();
        bindCalling();
        bindHelp();

        Observer<Integer> hidden = count -> {
            int shown = count == null ? 0 : count;
            ui.clearHiddenButton.setText(activity.getString(R.string.clear_hidden_stations, shown));
            ui.clearHiddenButton.setEnabled(shown > 0);
        };
        GeneralVariables.mutableHiddenCount.observe(dialog, hidden);
    }

    private void bindMode() {
        ui.messageModeRadioGroup.check(preferences().simpleCallItemMode
                ? ui.msgSimpleRadioButton.getId() : ui.msgStandardRadioButton.getId());
        View.OnClickListener messageMode = view -> {
            settings().setSimpleCallItemMode(view == ui.msgSimpleRadioButton);
        };
        ui.msgStandardRadioButton.setOnClickListener(messageMode);
        ui.msgSimpleRadioButton.setOnClickListener(messageMode);
    }

    private void bindDecoding() {
        IntChoiceAdapter depth = IntChoiceAdapter.resource(activity, R.array.decode_mode_str_array);
        choice(ui.decodeModeSpinner, depth, depth.getPosition(preferences().deepDecodeMode),
                depth::getValue, () -> preferences().deepDecodeMode,
                settings()::setDeepDecodeMode);
    }

    private void bindTransmit() {
        ui.inputFreqEditor.setText(GeneralVariables.getBaseFrequencyStr());
        ui.inputFreqEditor.setEnabled(!preferences().synFrequency);
        ui.inputFreqEditor.addTextChangedListener(afterChange(this::saveTone));
        ui.synFrequencySwitch.setChecked(preferences().synFrequency);
        ui.synFrequencySwitch.setOnCheckedChangeListener((button, follow) -> {
            settings().setSynFrequency(follow);
            // Leaving it on returns to the tone in the box.
            if (!follow) saveTone(ui.inputFreqEditor.getText().toString());
            ui.inputFreqEditor.setEnabled(!follow);
        });

        ui.inputTransDelayEdit.setText(GeneralVariables.getTransmitDelayStr());
        ui.inputTransDelayEdit.addTextChangedListener(afterChange(settings()::editTransmitDelay));

        // 0-190 ms in 10 ms steps.
        choice(ui.pttDelayOffsetSpinner, IntChoiceAdapter.delays(activity), preferences().pttDelay / 10,
                index -> index * 10, () -> preferences().pttDelay,
                settings()::setPttDelay);
        IntChoiceAdapter supervision = IntChoiceAdapter.supervision(activity);
        choice(ui.launchSupervisionSpinner, supervision, IntChoiceAdapter.supervisionPosition(preferences().launchSupervision),
                supervision::getValue, () -> preferences().launchSupervision,
                settings()::setLaunchSupervision);
        choice(ui.noResponseCountSpinner, IntChoiceAdapter.replyLimits(activity), preferences().noReplyLimit,
                index -> index, () -> preferences().noReplyLimit,
                settings()::setNoReplyLimit);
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
        ui.followCQSwitch.setChecked(preferences().autoFollowCQ);
        ui.followCQSwitch.setOnCheckedChangeListener((button, follow) -> {
            settings().setAutoFollowCQ(follow);
        });
        IntChoiceAdapter order = IntChoiceAdapter.resource(activity, R.array.cq_order_opt_str_array);
        choice(ui.cqOrderOptSpinner, order, order.getPosition(preferences().autoFollowCQOrder),
                order::getValue, () -> preferences().autoFollowCQOrder,
                settings()::setAutoFollowCQOrder);
        IntChoiceAdapter filter = IntChoiceAdapter.resource(activity, R.array.cq_filter_opt_str_array);
        choice(ui.cqFilterOptSpinner, filter, filter.getPosition(preferences().qsoFilterOpt),
                filter::getValue, () -> preferences().qsoFilterOpt,
                settings()::setQsoFilterOpt);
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
        ui.inputSotaMatEdit.setText(preferences().sotamat);
        ui.inputSotaMatEdit.addTextChangedListener(afterChange(text -> {
            settings().setSotamat(text.toUpperCase().trim());
        }));
    }

    private void bindHelp() {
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
                        IntConsumer apply) {
        spinner.setAdapter(adapter);
        spinner.setSelection(position, false);
        spinner.setOnItemSelectedListener(selected(index -> {
            int value = valueAt.applyAsInt(index);
            if (value == current.getAsInt()) return;
            apply.accept(value);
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
