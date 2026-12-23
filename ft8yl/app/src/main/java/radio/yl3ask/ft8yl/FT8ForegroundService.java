package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import radio.yl3ask.ft8yl.rigs.BaseRigOperation;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import androidx.lifecycle.LifecycleService;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;

import android.os.Looper;
import android.os.SystemClock;
import java.util.Objects;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.TransmitCallsign;

/** Keeps the active radio session visible while the user briefly switches apps. */
public class FT8ForegroundService extends LifecycleService {
    private RadioSession session;
    private static final String CHANNEL = "radio_session";
    private static final String STOP_TX = BuildConfig.APPLICATION_ID + ".STOP_TX";
    private static final int ID = 802, WARNING_ID = 803;
    private static final String WARNING_CHANNEL = "listening_timeout";
    private static final String CONTINUE = BuildConfig.APPLICATION_ID + ".CONTINUE_LISTENING";
    private static final String OVERNIGHT = BuildConfig.APPLICATION_ID + ".LISTEN_OVERNIGHT";
    private ListeningTimeout.State warning = ListeningTimeout.State.NONE;
    private boolean lowBattery;
    private final android.content.BroadcastReceiver battery = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            int level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
            lowBattery = level >= 0 && scale > 0 && 100L * level <= 15L * scale
                    && intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) == 0;
        }
    };
    private final android.content.BroadcastReceiver screenOff = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) { stopTransmitIfLocked(); }
    };
    private static volatile FT8ForegroundService instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Status incoming;
    private long incomingUntil;
    /** Last decoded message addressed to us, shown as the RX line. */
    private String lastReceived;
    private String lastVibrated;
    private Status lastStatus;

    private static final class Status {
        final String title;
        final String body;
        final String chip;
        final int percent;
        final boolean canStop;
        /** When the operator watchdog ends TX, on the elapsed clock; 0 with TX off. */
        long deadline;

        Status(String title, String body, String chip, int percent, boolean canStop) {
            this.title = title;
            this.body = body;
            this.chip = chip;
            this.percent = percent;
            this.canStop = canStop;
        }

        boolean matches(Status other) {
            return other != null && percent == other.percent && canStop == other.canStop && deadline == other.deadline
                    && title.equals(other.title) && Objects.equals(body, other.body)
                    && Objects.equals(chip, other.chip);
        }
    }

    private Status status() {
        Status current = describe();
        FT8TransmitSignal tx = session == null ? null : session.model.ft8TransmitSignal;
        if (tx != null) current.deadline = tx.watchdog.deadline();
        return current;
    }

    private void updateNotification() {
        Status current = status();
        if (current.matches(lastStatus)) return;
        getSystemService(NotificationManager.class).notify(ID, notification(current));
        lastStatus = current;
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (session == null) return;
            stopTransmitIfLocked();
            if (checkTimeout()) return;
            updateNotification();
            handler.postDelayed(this, 1000);
        }
    };

    private Notification.Action listeningAction(String action, int label) {
        Intent intent = new Intent(this, FT8ForegroundService.class).setAction(action);
        PendingIntent pending = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, getString(label), pending).build();
    }

    /**
     * Nobody watches a locked phone or a dark screen, so transmitting stops at once and receiving
     * goes on. This asks the device, not the activity, which also stops on rotation and app switches.
     */
    private void stopTransmitIfLocked() {
        FT8TransmitSignal tx = session == null ? null : session.model.ft8TransmitSignal;
        if (tx == null || !tx.isActivated()) return;
        if (getSystemService(android.os.PowerManager.class).isInteractive()
                && !getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()) return;
        GeneralVariables.log("FT8ForegroundService", "TX stopped: the phone is locked");
        tx.setActivated(false);
        updateNotification();
    }

    private boolean checkTimeout() {
        MainViewModel vm = session.model;
        boolean unattended = (!getSystemService(android.os.PowerManager.class).isInteractive()
                || (warning != ListeningTimeout.State.NONE && getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()))
                && (vm.baseRig != null || (vm.hamRecorder != null && vm.hamRecorder.isRunning()));
        ListeningTimeout.State next = vm.listeningTimeout.tick(SystemClock.elapsedRealtime(), unattended, lowBattery);
        if (next == warning) return false;
        warning = next;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.cancel(WARNING_ID);
        if (next == ListeningTimeout.State.STOP) {
            android.util.Log.i("FT8YL", "Closing unattended radio session");
            if (vm.ft8TransmitSignal != null) vm.ft8TransmitSignal.setActivated(false);
            stopSelf();
            return true;
        }
        if (next == ListeningTimeout.State.NONE) return false;
        boolean low = next == ListeningTimeout.State.LOW;
        Notification.Builder prompt = new Notification.Builder(this, WARNING_CHANNEL)
                .setSmallIcon(R.drawable.lucide_radio_tower)
                .setContentTitle(getString(low ? R.string.listen_low : R.string.listen_ask))
                .setContentText(getString(low ? R.string.listen_charge : R.string.listen_timeout))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setTimeoutAfter(300_000);
        if (!low) prompt.addAction(listeningAction(CONTINUE, R.string.listen_continue))
                .addAction(listeningAction(OVERNIGHT, R.string.listen_overnight));
        manager.notify(WARNING_ID, prompt.build());
        return false;
    }

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Radio session", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Receive and transmit status while FT8YL is running");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(WARNING_CHANNEL, getString(R.string.listen_channel),
                        NotificationManager.IMPORTANCE_DEFAULT));
        registerReceiver(battery, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerReceiver(screenOff, new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF));
        session = ((AppContext) getApplication()).session;
        instance = this;
        lastStatus = status();
        startForeground(ID, notification(lastStatus));
        handler.post(refresh);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        if (session == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (intent != null && (CONTINUE.equals(intent.getAction()) || OVERNIGHT.equals(intent.getAction()))) {
            if (session.model.listeningTimeout.respond(OVERNIGHT.equals(intent.getAction()))) {
                warning = ListeningTimeout.State.NONE;
                getSystemService(NotificationManager.class).cancel(WARNING_ID);
            }
        }
        if (intent != null && STOP_TX.equals(intent.getAction())) {
            MainViewModel vm = session.model;
            if (vm.ft8TransmitSignal != null) vm.ft8TransmitSignal.setActivated(false);
            updateNotification();
        }
        return START_NOT_STICKY;
    }

    public static void refreshNotification() {
        FT8ForegroundService service = instance;
        if (service != null) service.handler.post(() -> {
            service.lastStatus = null;
            service.updateNotification();
        });
    }

    /** Called for new decoded messages only, not for historical list updates. */
    public static void incomingCall(Ft8Message message) {
        FT8ForegroundService service = instance;
        if (service == null || message == null || !GeneralVariables.checkIsMyCallsign(message.callsignTo)
                || GeneralVariables.checkIsMyCallsign(message.callsignFrom)) return;
        String from = message.callsignFrom;
        if (from == null || from.isEmpty()) return;
        String decoded = message.getMessageText().trim();
        service.handler.post(() -> {
            service.incoming = new Status(service.getString(R.string.session_called_by, from),
                    decoded, from, -1, false);
            service.incomingUntil = SystemClock.elapsedRealtime() + 30000;
            service.lastReceived = decoded;
            service.vibrateOn73(from, decoded, message.getSlotStartUtc());
            service.updateNotification();
        });
    }

    /** A short buzz when a station sends us RR73 or 73, once per message. */
    private void vibrateOn73(String from, String decoded, long slotUtc) {
        if (!preferences().vibrateOn73) return;
        String[] words = decoded.split("\\s+");
        String last = words[words.length - 1];
        if (!last.equals("73") && !last.equals("RR73")) return;
        String key = from + "@" + slotUtc;
        if (key.equals(lastVibrated)) return;
        lastVibrated = key;
        android.os.Vibrator vibrator = getSystemService(android.os.Vibrator.class);
        if (vibrator != null && vibrator.hasVibrator())
            vibrator.vibrate(android.os.VibrationEffect.createOneShot(80, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /** "TX: queued message" while transmit is enabled, then "RX: last message to us". */
    private String sessionLines(FT8TransmitSignal tx) {
        StringBuilder lines = new StringBuilder();
        Ft8Message queued = tx.isActivated() ? tx.getCurrentMessage() : null;
        if (queued != null) lines.append("TX: ").append(queued.getMessageText().trim());
        else if (tx.watchdog.hasExpired()) lines.append(getString(R.string.session_watchdog_expired));
        if (lastReceived != null) {
            if (lines.length() > 0) lines.append('\n');
            lines.append("RX: ").append(lastReceived);
        }
        return lines.length() == 0 ? null : lines.toString();
    }

    private Status describe() {
        MainViewModel vm = session == null ? null : session.model;
        if (vm == null || vm.ft8TransmitSignal == null)
            return new Status(getString(R.string.session_starting), null, null, -1, false);
        FT8TransmitSignal tx = vm.ft8TransmitSignal;
        boolean canStop = tx.isActivated();
        if (tx.isTransmitting()) {
            Ft8Message message = tx.getCurrentMessage();
            String to = message == null ? null : message.callsignTo;
            boolean directed = to != null && !to.isEmpty() && !"CQ".equalsIgnoreCase(to);
            return new Status(directed ? getString(R.string.session_transmitting_to, to)
                    : getString(R.string.session_transmitting), message == null ? null : message.getMessageText().trim(),
                    directed ? to : "TX", tx.getTransmitPercent(), canStop);
        }
        if (incoming != null && SystemClock.elapsedRealtime() < incomingUntil)
            return new Status(incoming.title, sessionLines(tx), incoming.chip, -1, canStop);
        if (canStop) {
            TransmitCallsign target = tx.mutableToCallsign.getValue();
            String call = target == null || target.callsign == null ? "CQ" : target.callsign;
            String lines = sessionLines(tx);
            return new Status(getString(R.string.session_calling, call),
                    lines != null ? lines : getString(R.string.session_tx_enabled), call, -1, true);
        }
        boolean receiving = vm.hamRecorder != null && vm.hamRecorder.isRunning();
        if (!receiving) return new Status(getString(R.string.spectrum_paused), null, null, -1, false);
        return new Status(getString(R.string.session_receiving_on, BaseRigOperation.getFrequencyStr(RadioState.current().band)),
                sessionLines(tx), "RX", -1, false);
    }

    private Notification notification(Status status) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openIntent = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, FT8ForegroundService.class).setAction(STOP_TX);
        PendingIntent stopIntent = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.lucide_radio_tower)
                .setContentTitle(status.title).setContentText(firstLine(status.body))
                .setContentIntent(openIntent).setOngoing(true).setOnlyAlertOnce(true);
        if (status.canStop) builder.addAction(new Notification.Action.Builder(null,
                getString(R.string.session_stop_transmit), stopIntent).build());
        // The system counts this down by itself; it is posted again only when the deadline moves.
        if (status.deadline != 0) builder.setSubText(getString(R.string.session_watchdog))
                .setWhen(System.currentTimeMillis() + status.deadline - SystemClock.elapsedRealtime())
                .setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        if (Build.VERSION.SDK_INT >= 36 && status.chip != null) {
            builder.setRequestPromotedOngoing(true);
            builder.setShortCriticalText(status.chip);
        }
        if (status.percent < 0 && status.body != null && status.body.indexOf('\n') >= 0)
            builder.setStyle(new Notification.BigTextStyle().bigText(status.body));
        if (status.percent >= 0) {
            if (Build.VERSION.SDK_INT >= 36)
                builder.setStyle(new Notification.ProgressStyle().setProgressSegments(java.util.Collections.singletonList(
                        new Notification.ProgressStyle.Segment(100))).setProgress(status.percent));
            else builder.setProgress(100, status.percent, false);
        }
        return builder.build();
    }

    private static String firstLine(String text) {
        if (text == null) return null;
        int end = text.indexOf('\n');
        return end < 0 ? text : text.substring(0, end);
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        MainViewModel vm = session == null ? null : session.model;
        if (vm != null && vm.ft8TransmitSignal != null) vm.ft8TransmitSignal.setActivated(false);
        if (vm != null && vm.hamRecorder != null) vm.hamRecorder.stopRecord();
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    /** An activity must not resume with a model cleared by service shutdown: its fragments would
     * start a second, unstarted session. A launcher can relaunch a task while removing it. */
    private void finishActivities() {
        for (android.app.ActivityManager.AppTask task :
                getSystemService(android.app.ActivityManager.class).getAppTasks()) {
            try {
                android.content.ComponentName base = task.getTaskInfo().baseActivity;
                if (base != null && base.getClassName().equals(MainActivity.class.getName()))
                    task.finishAndRemoveTask();
            } catch (IllegalArgumentException alreadyRemoved) { }
        }
    }

    @Override public void onDestroy() {
        finishActivities();
        unregisterReceiver(battery);
        unregisterReceiver(screenOff);
        getSystemService(NotificationManager.class).cancel(WARNING_ID);
        handler.removeCallbacksAndMessages(null);
        if (instance == this) instance = null;
        if (session != null) session.close();
        session = null;
        super.onDestroy();
    }


}
