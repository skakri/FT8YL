package radio.yl3ask.ft8yl.ui;

import android.os.Bundle;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.ComponentDialog;
import androidx.lifecycle.MutableLiveData;

import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;

public final class ShareLogsProgressDialog extends ComponentDialog {
    private final MainViewModel model;
    private final boolean importing;

    public ShareLogsProgressDialog(ComponentActivity activity, MainViewModel model, boolean importing) {
        super(activity, R.style.ShareProgressDialog);
        this.model = model;
        this.importing = importing;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.share_file_progress_dialog);
        setCancelable(false);
        TextView title = findViewById(R.id.shareProgressTextView);
        title.setText(importing ? R.string.share_import_log_data : R.string.preparing_log_data);
        findViewById(R.id.cancelShareButton).setOnClickListener(view -> running().postValue(false));
    }

    private MutableLiveData<Boolean> running() {
        return importing ? model.mutableImportShareRunning : model.mutableShareRunning;
    }

    @Override protected void onStart() {
        super.onStart();
        TextView info = findViewById(R.id.shareDataInfoTextView);
        ProgressBar progress = findViewById(R.id.shareFileDataProgressBar);
        model.mutableShareInfo.observe(this, info::setText);
        model.mutableShareCount.observe(this, progress::setMax);
        model.mutableSharePosition.observe(this, progress::setProgress);
        running().observe(this, active -> { if (Boolean.FALSE.equals(active)) dismiss(); });
    }
}
