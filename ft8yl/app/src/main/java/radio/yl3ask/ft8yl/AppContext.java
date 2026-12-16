package radio.yl3ask.ft8yl;

import android.app.Application;
import android.content.Context;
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

    /** Upload and logging settings for this process, saved in the config table. */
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
        });
        return settings;
    }

    public static Context getContext() {
        return AppContext.context;
    }
	

	
}