package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatDialog;
import radio.yl3ask.ft8yl.databinding.SettingsPanelBinding;

/** Shared scrollable side panel with a fixed title and close target. */
public class SettingsPanelDialog extends AppCompatDialog {
    private final SettingsPanelBinding panel;

    public SettingsPanelDialog(Context context, @StringRes int title) {
        super(context);
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        panel = SettingsPanelBinding.inflate(getLayoutInflater());
        panel.panelTitle.setText(title);
        panel.closeSettings.setOnClickListener(v -> dismiss());
        setContentView(panel.getRoot());
        setCanceledOnTouchOutside(true);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.END);
        window.setDimAmount(0.35f);
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        window.setLayout(Math.min(metrics.widthPixels, Math.round(360 * metrics.density)),
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    public final void setBody(View content) {
        panel.panelBody.addView(content);
    }
}
