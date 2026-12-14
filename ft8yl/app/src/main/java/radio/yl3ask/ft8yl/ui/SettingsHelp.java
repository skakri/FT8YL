package radio.yl3ask.ft8yl.ui;

import android.app.Activity;
import android.view.View;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.FragmentConfigBinding;

final class SettingsHelp {
    private SettingsHelp() {}

    static void bind(Activity activity, FragmentConfigBinding ui) {
        help(activity, ui.callsignHelpImageButton, R.string.callsign_help);
        help(activity, ui.maidenGridImageButton, R.string.maidenhead_help);
        help(activity, ui.timeOffsetImageButton, R.string.timeoffset_help);
        help(activity, ui.serialHelpImageButton, R.string.serial_setting_help);
        help(activity, ui.controlModeHelpImageButton, R.string.controlMode_help);
        help(activity, ui.baudRateHelpImageButton, R.string.civ_help);
        help(activity, ui.rigNameHelpImageButton, R.string.rig_model_help);
        help(activity, ui.connectModeHelpImageButton, R.string.connectMode_help);
        help(activity, ui.swlHelpButton, R.string.swlMode_help);
        help(activity, ui.audioOutputImageButton, R.string.audio_output_help);
        help(activity, ui.clearCacheHelpButton, R.string.clear_cache_data_help);
        ui.aboutButton.setOnClickListener(v -> new HelpDialog(activity, activity, "readme.txt", true).show());
    }

    private static void help(Activity activity, View button, int resource) {
        button.setOnClickListener(v -> new HelpDialog(activity, activity, activity.getString(resource), true).show());
    }
}
