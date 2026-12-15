package radio.yl3ask.ft8yl.utils;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.ui.ErrorActivity;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

public class CrashHandler implements Thread.UncaughtExceptionHandler {

    private static final String TAG = "CrashHandler";
    private static CrashHandler instance = null;
    private Context context;
    private Thread.UncaughtExceptionHandler defaultHandler;

    private CrashHandler(Context context) {
        this.context = context.getApplicationContext();
    }

    public static void init(Context context) {
        if (instance == null) {
            instance = new CrashHandler(context);
            instance.defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(instance);
        }
    }

    @Override
    public void uncaughtException(Thread thread, Throwable ex) {
        try {
            String logContent = collectExceptionInfo(ex);
            GeneralVariables.writeErrorLog(context, logContent);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to write the log", t);
        }

        try {
            // ErrorActivity reads the log itself: a path, unlike the full log, always fits an Intent.
            Intent intent = new Intent(context, ErrorActivity.class);
            intent.putExtra("error_log_path", new java.io.File(context.getFilesDir(), "ft8tw_log.txt").getAbsolutePath());
            intent.putExtra("error_title", context.getString(radio.yl3ask.ft8yl.R.string.error_title));
            intent.putExtra("debug", "0");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to start ErrorActivity", t);
        }

        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(1);
    }

    private String collectExceptionInfo(Throwable ex) {
        StringWriter sw = new StringWriter();
        ex.printStackTrace(new PrintWriter(sw));
        String stackTrace = sw.toString();

        // Keep only the first 1000 chars
		int maxLength = 10000;
        if (stackTrace.length() > maxLength) {
            stackTrace = stackTrace.substring(0, 1000) + "\n...(truncated)...";
        }

        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
        return "\n" + time + "\n" +
                "--------------------\n" +
                stackTrace +
                "\n--------------------\n";
    }
}