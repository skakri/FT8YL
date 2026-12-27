package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.ui.ToastMessage;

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
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.TransmitCallsign;

/** Keeps the active radio session visible while the user briefly switches apps. */
public class FT8ForegroundService extends LifecycleService {
    private RadioSession session;
    private static final String CHANNEL = "radio_session";
    private static final String STOP_TX = BuildConfig.APPLICATION_ID + ".STOP_TX";
    private static final int ID = 802, WARNING_ID = 803, STOP_ALERT = 804, CALL_ALERT = 805, PTT_ALERT = 806;
    private static final String ALERT_CHANNEL = "radio_alerts";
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
        @Override public void onReceive(android.content.Context context, Intent intent) {
            watchLock();
            updateNotification();
        }
    };
    private static volatile FT8ForegroundService instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Who called us while TX was off, shown until callerUntil. */
    private String caller;
    private long callerUntil;
    private String lastVibrated;
    private SessionStatus lastStatus;
    private SessionStatus.Stop lastStop = SessionStatus.Stop.NONE;
    /** Stations we alerted about; each calls once until TX is enabled. */
    private final java.util.Set<String> alerted = new java.util.HashSet<>();
    private boolean alerting;
    /** The caller alert as last posted, null when nobody waits for a choice. */
    private String choice;
    private FT8TransmitSignal observed;

    private FT8TransmitSignal transmitter() { return session == null ? null : session.model.ft8TransmitSignal; }

    private SessionStatus status() {
        SessionStatus.Input in = new SessionStatus.Input();
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return SessionStatus.of(in);
        MainViewModel vm = session.model;
        long now = SystemClock.elapsedRealtime();
        in.lostAt = vm.linkLostAt;
        in.reconnecting = vm.linkReconnecting;
        BaseRig rig = vm.baseRig;
        int mode = preferences().connectMode;
        in.link = in.lostAt != 0 ? SessionStatus.Link.LOST
                : rig == null || (mode != ConnectMode.DIGIBRIG && mode != ConnectMode.NETWORK) ? SessionStatus.Link.NONE
                : rig.isConnected() ? SessionStatus.Link.UP : SessionStatus.Link.CONNECTING;
        in.receiving = vm.hamRecorder != null && vm.hamRecorder.isRunning();
        in.frequency = BaseRigOperation.getFrequencyStr(RadioState.current().band);
        in.heard = vm.heard();
        in.txEnabled = tx.isActivated();
        in.onAir = tx.isTransmitting();
        in.freeText = tx.isTransmitFreeText();
        in.finishing = tx.isFinishing() && !tx.isGoingOn();
        in.listening = tx.isListening();
        TransmitCallsign target = tx.mutableToCallsign.getValue();
        in.station = target == null || in.freeText || "CQ".equals(target.callsign) ? null : target.callsign;
        Integer step = tx.mutableFunctionOrder.getValue();
        in.step = step == null ? 0 : step;
        in.attempts = preferences().noReplyLimit;
        in.attempt = tx.noReplyCount() + 1;
        if (in.attempts > 0) in.attempt = Math.min(in.attempt, in.attempts);
        in.deadline = tx.watchdog.deadline();
        in.stop = tx.stopped();
        if (now < callerUntil) in.caller = caller;
        java.util.List<radio.yl3ask.ft8yl.ft8transmit.Caller> callers = tx.mutableCallers.getValue();
        if (tx.isChoosing() && !callers.isEmpty()) {
            in.choosing = callers.size();
            in.caller = callers.get(0).callsign;
        }
        return SessionStatus.of(in);
    }

    private void updateNotification() {
        updateAlerts();
        SessionStatus current = status();
        if (current.equals(lastStatus)) return;
        getSystemService(NotificationManager.class).notify(ID, notification(current));
        lastStatus = current;
    }

    /** One alert for each time TX stops by itself. They end when the operator is back. */
    private void updateAlerts() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        boolean enabled = tx.isActivated();
        if (enabled) alerted.clear();
        boolean choosing = enabled && tx.isChoosing();
        if (alerting && ((enabled && !choosing) || ToastMessage.onScreen())) {
            for (int id : new int[]{STOP_ALERT, CALL_ALERT, PTT_ALERT})
                getSystemService(NotificationManager.class).cancel(id);
            alerting = false;
        }
        SessionStatus calling = choosing ? status() : null;
        // Later callers change the alert in silence, unless the operator dismissed it.
        if (choosing && !calling.title.equals(choice) && (choice == null || isShown(CALL_ALERT)))
            alert(CALL_ALERT, calling.title, calling.text);
        choice = choosing ? calling.title : null;
        SessionStatus.Stop stop = tx.stopped();
        if (stop == lastStop) return;
        lastStop = stop;
        String[] text = SessionStatus.alert(stop, tx.stopDetail(), session.model.linkReconnecting);
        if (text != null) alert(STOP_ALERT, text[0], text[1]);
    }

    private boolean isShown(int id) {
        for (android.service.notification.StatusBarNotification posted
                : getSystemService(NotificationManager.class).getActiveNotifications())
            if (posted.getId() == id) return true;
        return false;
    }

    /** Nothing while the app is on screen, where notices say the same. */
    private void alert(int id, String title, String text) {
        if (ToastMessage.onScreen()) return;
        alerting = true;
        getSystemService(NotificationManager.class).notify(id, new Notification.Builder(this, ALERT_CHANNEL)
                .setSmallIcon(R.drawable.ft8yl_small).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openApp()).setAutoCancel(true).setOnlyAlertOnce(true).build());
    }

    private PendingIntent openApp() {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Changes show at once; the refresh each second is for what has no event. */
    private void observeTransmitter() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null || tx == observed) return;
        observed = tx;
        tx.mutableIsActivated.observe(this, on -> updateNotification());
        tx.mutableIsTransmitting.observe(this, on -> updateNotification());
        tx.mutableCallers.observe(this, callers -> updateNotification());
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (session == null) return;
            watchLock();
            if (checkTimeout()) return;
            observeTransmitter();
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
     * Tells the watchdog about a locked phone or a dark screen, which nobody watches. This asks the
     * device, not the activity, which also stops on rotation and app switches.
     */
    private void watchLock() {
        FT8TransmitSignal tx = session == null ? null : session.model.ft8TransmitSignal;
        if (tx == null) return;
        tx.watchdog.setLocked(!getSystemService(android.os.PowerManager.class).isInteractive()
                || getSystemService(android.app.KeyguardManager.class).isKeyguardLocked());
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
                .setSmallIcon(R.drawable.ft8yl_small)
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
        NotificationChannel alerts = new NotificationChannel(ALERT_CHANNEL, getString(R.string.alert_channel),
                NotificationManager.IMPORTANCE_HIGH);
        alerts.setDescription(getString(R.string.alert_channel_help));
        getSystemService(NotificationManager.class).createNotificationChannel(alerts);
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

    /** Something the notification shows has changed. Any thread. */
    static void update() {
        FT8ForegroundService service = instance;
        if (service != null) service.handler.post(service::updateNotification);
    }

    static void pttStuck() {
        FT8ForegroundService service = instance;
        if (service != null) service.handler.post(() ->
                service.alert(PTT_ALERT, "Radio may still be transmitting", "Check the radio now"));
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
            service.vibrateOn73(from, decoded, message.getSlotStartUtc());
            service.called(from, decoded);
        });
    }

    /** With TX on the app answers by itself, and a 73 needs no answer. */
    private void called(String from, String decoded) {
        FT8TransmitSignal tx = transmitter();
        if (tx == null || tx.isActivated() || decoded.endsWith("73") || decoded.endsWith("RRR")) return;
        caller = from;
        callerUntil = SystemClock.elapsedRealtime() + 30_000;
        if (alerted.add(from)) alert(CALL_ALERT, from + " is calling you", "TX is off, open to answer");
        updateNotification();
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

    private Notification notification(SessionStatus status) {
        Intent stop = new Intent(this, FT8ForegroundService.class).setAction(STOP_TX);
        PendingIntent stopIntent = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(status.onAir ? R.drawable.mark_transmit : R.drawable.ft8yl_small)
                .setContentTitle(status.title).setContentText(status.text)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openApp()).setOngoing(true).setOnlyAlertOnce(true);
        if (status.canStop) builder.addAction(new Notification.Action.Builder(null,
                getString(R.string.session_stop_transmit), stopIntent).build());
        if (Build.VERSION.SDK_INT >= 36) {
            // The builder's own method came with 36.1.
            android.os.Bundle live = new android.os.Bundle();
            live.putBoolean("android.requestPromotedOngoing", true);
            builder.addExtras(live);
            builder.setShortCriticalText(status.chip);
        }
        if (Build.VERSION.SDK_INT >= 37) builder.setStyle(metrics(status));
        // The system counts this down by itself; it is posted again only when the deadline moves.
        else if (status.deadline != 0) builder.setSubText(getString(R.string.session_tx_stops))
                .setWhen(System.currentTimeMillis() + status.deadline - SystemClock.elapsedRealtime())
                .setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        return builder.build();
    }

    @androidx.annotation.RequiresApi(37)
    private static Notification.Style metrics(SessionStatus status) {
        Notification.MetricStyle style = new Notification.MetricStyle();
        for (SessionStatus.Value value : status.values) {
            int format = Notification.Metric.TimeDifference.FORMAT_CHRONOMETER;
            Notification.Metric.MetricValue shown = value.text != null ? new Notification.Metric.FixedText(value.text)
                    : value.countsUp ? Notification.Metric.TimeDifference.forStopwatch(value.at, format)
                    : Notification.Metric.TimeDifference.forTimer(value.at, format);
            style.addMetric(new Notification.Metric(shown, value.label, color(value.tone)));
        }
        return style;
    }

    @androidx.annotation.RequiresApi(37)
    private static int color(SessionStatus.Tone tone) {
        switch (tone) {
            case GOOD: return Notification.SEMANTIC_STYLE_SAFE;
            case CAUTION: return Notification.SEMANTIC_STYLE_CAUTION;
            case ON_AIR: return Notification.SEMANTIC_STYLE_DANGER;
            default: return Notification.SEMANTIC_STYLE_UNSPECIFIED;
        }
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
        for (int id : new int[]{WARNING_ID, STOP_ALERT, CALL_ALERT})
            getSystemService(NotificationManager.class).cancel(id);
        handler.removeCallbacksAndMessages(null);
        if (instance == this) instance = null;
        if (session != null) session.close();
        session = null;
        super.onDestroy();
    }


}
