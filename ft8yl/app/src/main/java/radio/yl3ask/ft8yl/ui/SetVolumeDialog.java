package radio.yl3ask.ft8yl.ui;
/**
 * Dialog for setting the output signal level.
 * @author BGY70Z
 * @date 2023-03-20
 */
 
import android.annotation.SuppressLint;
import androidx.activity.ComponentDialog;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.SeekBar;
import android.widget.TextView;


import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.settings.SettingsRepository;
import radio.yl3ask.ft8yl.R;

/** Shows the saved transmit level; only a drag by the user saves a new one. */
public class SetVolumeDialog extends ComponentDialog {
    private TextView volumeValueMessage;
    private SeekBar volumeSeekBar;
    private final SettingsRepository settings;
    private VolumeProgress volumeProgress;

    public SetVolumeDialog(Context context, SettingsRepository settings) {
		super(context, R.style.HelpDialog);
        this.settings = settings;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.set_volume_dialog);
		volumeValueMessage = (TextView) findViewById(R.id.volumeValueMessage);
		volumeSeekBar = (SeekBar) findViewById(R.id.volumeSeekBar);
		volumeProgress=(VolumeProgress) findViewById(R.id.volumeProgress);
		volumeProgress.setAlarmValue(1.1f);
		volumeProgress.setValueColor(getContext().getColor(R.color.volume_progress_value));//white
        render(settings.getCurrent().volume);
        volumeSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                // Rendering a saved value moves the bar too; that must not save it again.
                if (fromUser) settings.setVolumePercent(progress);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        // Collected only while shown: another dialog's change shows here as well.
        StateFlows.observe(this, settings.getSettings(), saved -> render(saved.volume));
    }

    private void render(float volume) {
        volumeValueMessage.setText(String.format(
                GeneralVariables.getStringFromResource(R.string.volume_percent), volume * 100f));
        volumeProgress.setPercent(volume);
        int percent = Math.round(volume * 100f);
        if (volumeSeekBar.getProgress() != percent) volumeSeekBar.setProgress(percent);
    }

    @Override
    public void show() {
        super.show();
        WindowManager.LayoutParams params = getWindow().getAttributes();
        //Dialog size: 60% of the screen
        int height = getWindow().getWindowManager().getDefaultDisplay().getHeight();
        int width = getWindow().getWindowManager().getDefaultDisplay().getWidth();
        if (width > height) {
            params.width = (int) (width * 0.7);
            //params.height = (int) (height * 0.6);
        } else {
            params.width = (int) (width * 0.95);
            //params.height = (int) (height * 0.5);
        }
        getWindow().setAttributes(params);
    }
}
