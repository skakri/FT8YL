package radio.yl3ask.ft8yl;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import androidx.core.app.NotificationCompat;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.TransmitCallsign;

/** Keeps the active radio session visible while the user briefly switches apps. */
public class FT8ForegroundService extends Service {
    private static final String STATUS_SEPARATOR = ", ";
    private static final String CHANNEL = "radio_session";
    private static final String STOP_TX = BuildConfig.APPLICATION_ID + ".STOP_TX";
    private static final int ID = 802;
    private static volatile FT8ForegroundService instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String incoming;
    private long incomingUntil;
    private String lastText = "";
    private boolean lastTxEnabled;
    private boolean transmitEnabled() {
        MainViewModel vm = MainViewModel.getMainInstance();
        return vm != null && vm.ft8TransmitSignal != null && vm.ft8TransmitSignal.isActivated();
    }
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            String text = status();
            boolean txEnabled = transmitEnabled();
            if (!text.equals(lastText) || txEnabled != lastTxEnabled) {
                lastText = text;
                lastTxEnabled = txEnabled;
                getSystemService(NotificationManager.class).notify(ID, notification(text));
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Radio session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Receive and transmit status while FT8YL is running");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
        instance = this;
        startForeground(ID, notification("Starting radio session"));
        handler.post(refresh);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP_TX.equals(intent.getAction())) {
            MainViewModel vm = MainViewModel.getMainInstance();
            if (vm != null && vm.ft8TransmitSignal != null) vm.ft8TransmitSignal.setActivated(false);
            lastText = "";
        }
        return START_NOT_STICKY;
    }

    public static void refreshNotification() {
        FT8ForegroundService service = instance;
        if (service != null) service.handler.post(() -> {
            service.lastText = service.status();
            service.getSystemService(NotificationManager.class).notify(ID, service.notification(service.lastText));
        });
    }

    /** Called for new decoded messages only, not for historical list updates. */
    public static void incomingCall(Ft8Message message) {
        FT8ForegroundService service = instance;
        if (service == null || message == null || !GeneralVariables.checkIsMyCallsign(message.callsignTo)
                || GeneralVariables.checkIsMyCallsign(message.callsignFrom)) return;
        String from = message.callsignFrom;
        if (from == null || from.isEmpty()) return;
        String to = message.callsignTo;
        String decoded = message.getMessageText().trim();
        service.handler.post(() -> {
            service.incoming = "Called by " + from + STATUS_SEPARATOR + from + " → " + to + STATUS_SEPARATOR + decoded;
            service.incomingUntil = android.os.SystemClock.elapsedRealtime() + 30000;
            service.lastText = "";
        });
    }

    private String status() {
        MainViewModel vm = MainViewModel.getMainInstance();
        if (vm == null || vm.ft8TransmitSignal == null) return "Radio session starting";
        FT8TransmitSignal tx = vm.ft8TransmitSignal;
        if (tx.isTransmitting()) {
            Ft8Message message = tx.getCurrentMessage();
            if (message == null) return "Transmitting";
            String from = message.callsignFrom;
            String to = message.callsignTo;
            String route = from == null || to == null ? "" : from + " → " + to + STATUS_SEPARATOR;
            return "Transmitting: " + route + message.getMessageText().trim();
        }
        if (android.os.SystemClock.elapsedRealtime() < incomingUntil) return incoming;
        if (tx.isActivated()) {
            TransmitCallsign target = tx.mutableToCallsign.getValue();
            return target == null || target.callsign == null || "CQ".equalsIgnoreCase(target.callsign)
                    ? "Calling CQ" + STATUS_SEPARATOR + "transmit enabled"
                    : "Calling " + target.callsign + STATUS_SEPARATOR + "transmit enabled";
        }
        return vm.hamRecorder != null && vm.hamRecorder.isRunning() ? "Receiving" : "Receive paused";
    }

    private Notification notification(String text) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openIntent = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, FT8ForegroundService.class).setAction(STOP_TX);
        PendingIntent stopIntent = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // Android 16 Live Updates may be displayed as a status-bar chip or in
        // the lock-screen Now Bar. The system and user decide whether to promote it.
        android.os.Bundle extras = new android.os.Bundle();
        if (Build.VERSION.SDK_INT >= 36) {
            String chip = null;
            if (text.startsWith("Transmitting")) {
                MainViewModel vm = MainViewModel.getMainInstance();
                Ft8Message message = vm == null || vm.ft8TransmitSignal == null
                        ? null : vm.ft8TransmitSignal.getCurrentMessage();
                String target = message == null ? null : message.callsignTo;
                chip = target == null || target.isEmpty() ? "TX" : target;
            } else if (text.startsWith("Called by ")) {
                int end = text.indexOf(STATUS_SEPARATOR);
                chip = text.substring("Called by ".length(), end < 0 ? text.length() : end);
            } else if (text.startsWith("Calling ")) {
                int end = text.indexOf(STATUS_SEPARATOR);
                chip = text.substring("Calling ".length(), end < 0 ? text.length() : end);
            }
            if (chip != null) {
                extras.putBoolean("android.requestPromotedOngoing", true);
                extras.putString("android.shortCriticalText", chip);
                // One UI may require these undocumented extras for its Now Bar.
                // Other devices use the standard Android Live Update above.
                if ("samsung".equalsIgnoreCase(Build.MANUFACTURER)) {
                    extras.putBoolean("android.ongoingActivityNoti.automation", true);
                    extras.putString("android.ongoingActivityNoti.automationPackage", getPackageName());
                }
            }
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL)
                .addExtras(extras)
                .setSmallIcon(R.drawable.lucide_wifi)
                .setContentTitle("FT8YL radio session")
                .setContentText(text).setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openIntent).setOngoing(true).setOnlyAlertOnce(true);
        if (transmitEnabled()) builder.addAction(0, "Stop transmit", stopIntent);
        Notification result = builder.build();
        if (Build.VERSION.SDK_INT >= 36 && extras.getBoolean("android.requestPromotedOngoing")) {
            return Notification.Builder.recoverBuilder(this, result)
                    .setStyle(new Notification.ProgressStyle().setProgressIndeterminate(true))
                    .setShortCriticalText(extras.getString("android.shortCriticalText"))
                    .build();
        }
        return result;
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        MainViewModel vm = MainViewModel.getMainInstance();
        if (vm != null && vm.ft8TransmitSignal != null) vm.ft8TransmitSignal.setActivated(false);
        if (vm != null && vm.hamRecorder != null) vm.hamRecorder.stopRecord();
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
