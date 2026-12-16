package radio.yl3ask.ft8yl.ui;

import android.os.Bundle;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.ComponentDialog;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.log.LogTransfer;

/** Shows one log transfer's progress; closes when it ends. Export and import each have their own. */
public final class ShareLogsProgressDialog extends ComponentDialog {
    private final LogTransfer transfer;
    private final boolean importing;

    public ShareLogsProgressDialog(ComponentActivity activity, LogTransfer transfer, boolean importing) {
        super(activity, R.style.ShareProgressDialog);
        this.transfer = transfer;
        this.importing = importing;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.share_file_progress_dialog);
        setCancelable(false);
        TextView title = findViewById(R.id.shareProgressTextView);
        title.setText(importing ? R.string.share_import_log_data : R.string.preparing_log_data);
        findViewById(R.id.cancelShareButton).setOnClickListener(view -> transfer.cancel());
        TextView info = findViewById(R.id.shareDataInfoTextView);
        ProgressBar progress = findViewById(R.id.shareFileDataProgressBar);
        // Collected only while shown; dismissing destroys this lifecycle and stops collection.
        StateFlows.observe(this, transfer.getProgress(), state -> {
            info.setText(state.info);
            progress.setMax(state.count);
            progress.setProgress(state.position);
            if (!state.running) dismiss();
        });
    }
}
