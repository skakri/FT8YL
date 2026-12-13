package radio.yl3ask.ft8yl.ui;

import android.app.Activity;
import android.content.Context;
import android.view.WindowManager;

public final class ScreenAwake {
    private static final String KEY = "keepScreenOn";

    private ScreenAwake() {}

    static boolean enabled(Context context) {
        return context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getBoolean(KEY, true);
    }

    static void set(Activity activity, boolean enabled) {
        activity.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply();
        apply(activity);
    }

    public static void apply(Activity activity) {
        activity.getWindow().setFlags(enabled(activity) ? WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON : 0,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
}
