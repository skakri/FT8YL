package radio.yl3ask.ft8yl;

import android.app.Application;
import android.content.Context;
import radio.yl3ask.ft8yl.settings.Settings;
import radio.yl3ask.ft8yl.settings.SettingsRepository;
import radio.yl3ask.ft8yl.utils.CrashHandler;

/** Owns process-wide setup, once per process: logging, crash handling and one-off cleanup. */
public class AppContext extends Application {
    private static Context context;
    RadioSession session;

    public void onCreate() {
        super.onCreate();
        AppContext.context = getApplicationContext();
        DebugLogPersistence.start(this);
        CrashHandler.init(this);
        GeneralVariables.initLogFile(this);
        // The osmdroid map is gone: drop its copied tile file and tile cache, off the main thread.
        java.io.File cache = getCacheDir(), files = getFilesDir();
        new Thread(() -> {
            deleteTree(new java.io.File(cache, "nightUSGS4Layer.sqlite"));
            deleteTree(new java.io.File(files, "osmdroid"));
        }, "old-map-cleanup").start();
    }

    private static void deleteTree(java.io.File file) {
        java.io.File[] children = file.listFiles();
        if (children != null) for (java.io.File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored: best effort, the files are only leftovers
        file.delete();
    }

    private static SettingsRepository settings;

    /** Process preferences backed by the config table and existing radio preferences. */
    public static synchronized SettingsRepository settings() {
        if (settings == null) settings = new SettingsRepository((key, value, secret) -> {
            String stored = value;
            if (secret) {
                try { stored = EncryptionUtil.encryptPassword(value, context); }
                catch (Exception error) {
                    android.util.Log.e("AppContext", "Could not store " + key, error);
                    return;
                }
            }
            radio.yl3ask.ft8yl.database.DatabaseOpr.getInstance(context, "data.db").writeConfig(key, stored, null);
        }, context.getSharedPreferences(radio.yl3ask.ft8yl.digibrig.HamlibModels.PREFERENCES, 0),
                context.getSharedPreferences("radio_modes", 0));
        return settings;
    }

    private static radio.yl3ask.ft8yl.settings.LayoutState layout;

    /** Screen layout the user arranged (split panes), kept between sessions. */
    public static synchronized radio.yl3ask.ft8yl.settings.LayoutState layout() {
        if (layout == null) layout = new radio.yl3ask.ft8yl.settings.LayoutState(
                context.getSharedPreferences("split_panes", 0));
        return layout;
    }

    public static Settings preferences() {
        return settings().getCurrent();
    }

    public static Context getContext() {
        return AppContext.context;
    }
	

	
}