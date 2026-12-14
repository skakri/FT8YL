package radio.yl3ask.ft8yl;

import android.app.Application;
import android.content.Context;
import radio.yl3ask.ft8yl.utils.CrashHandler;

public class AppContext extends Application {
    private static Context context;
    RadioSession session;

    public void onCreate() {
        super.onCreate();
        AppContext.context = getApplicationContext();
        DebugLogPersistence.start(this);
		CrashHandler.init(this);
    }

    public static Context getContext() {
        return AppContext.context;
    }
	

	
}