package android.content;

/** Test stub: the QSO stub plus the preference lookup HamlibModels uses. */
public class Context {
    public Context getApplicationContext() { return this; }
    public SharedPreferences getSharedPreferences(String name, int mode) { return null; }
    public static final int MODE_PRIVATE = 0;
    public static final String AUDIO_SERVICE = "audio";
    public static final String LOCATION_SERVICE = "location";
    public String getString(int id) { return ""; }
    public java.io.File getFilesDir() { return null; }
    public java.io.File getCacheDir() { return null; }
    public java.io.File getExternalCacheDir() { return null; }
    public Object getSystemService(String name) { return null; }
    public java.io.FileOutputStream openFileOutput(String name, int mode) throws java.io.FileNotFoundException { return null; }
    public java.io.FileInputStream openFileInput(String name) throws java.io.FileNotFoundException { return null; }
}
