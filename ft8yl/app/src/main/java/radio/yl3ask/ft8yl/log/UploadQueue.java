package radio.yl3ask.ft8yl.log;

import radio.yl3ask.ft8yl.AppContext;
import radio.yl3ask.ft8yl.settings.Settings;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.ConnectivityManager;
import android.net.Network;

import androidx.lifecycle.MutableLiveData;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import radio.yl3ask.ft8yl.LogExt;
import radio.yl3ask.ft8yl.ui.ToastMessage;

/**
 * Durable outbox for online logbooks. Each logged QSO is stored once per service, keyed by call,
 * date, minute, band and mode (UNIQUE, INSERT OR IGNORE), so it is never queued twice; it stays
 * until the logbook confirms it (a duplicate reply counts as confirmed). Temporary failures retry
 * with backoff, also after a restart and when the network comes back.
 */
public final class UploadQueue {
    private static final String TAG = "UploadQueue";
    private static final long MAX_BACKOFF_MS = TimeUnit.HOURS.toMillis(1);
    private static final long SETUP_RETRY_MS = TimeUnit.HOURS.toMillis(1);

    /** "Wavelog 2, QRZ 0" style count of QSOs still waiting, for Settings. */
    public static final MutableLiveData<String> mutablePending = new MutableLiveData<>("");

    private static UploadQueue instance;

    private final SQLiteDatabase db;
    private final List<LogUploader> uploaders = Arrays.asList(new WavelogUploader(), new QrzUploader());
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            runnable -> new Thread(runnable, "log-upload"));
    /** Services whose bad setup was already reported, so the toast is shown once per problem. */
    private final java.util.Set<String> setupReported = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private UploadQueue(Context context, SQLiteDatabase db) {
        this.db = db;
        db.execSQL("CREATE TABLE IF NOT EXISTS upload_queue ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, service TEXT NOT NULL, qso_key TEXT NOT NULL,"
                + " adif TEXT NOT NULL, state TEXT NOT NULL DEFAULT 'pending',"
                + " attempts INTEGER NOT NULL DEFAULT 0, next_attempt INTEGER NOT NULL DEFAULT 0,"
                + " last_error TEXT, created INTEGER NOT NULL DEFAULT 0, UNIQUE(service, qso_key))");
        worker.scheduleWithFixedDelay(this::drain, 2, 300, TimeUnit.SECONDS);
        worker.scheduleWithFixedDelay(this::syncConfirmations, 60, 3600, TimeUnit.SECONDS);
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        if (connectivity != null) {
            connectivity.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { kick(); }
            });
        }
    }

    /** Called once the log database is open; resumes anything left from earlier runs. */
    public static synchronized void start(Context context, SQLiteDatabase db) {
        if (instance == null) instance = new UploadQueue(context.getApplicationContext(), db);
        instance.kick();
    }

    /** Queue a freshly logged QSO for every enabled logbook. */
    public static void enqueue(QSLRecord record) {
        UploadQueue queue = instance;
        if (queue == null) return;
        Settings settings = AppContext.settings().getCurrent();
        for (LogUploader uploader : queue.uploaders) if (uploader.enabled(settings)) queue.add(record, uploader);
        queue.kick();
    }

    /** Queue a QSO for one logbook (manual bulk upload); returns false if it was queued before. */
    public static boolean enqueue(QSLRecord record, String service) {
        UploadQueue queue = instance;
        if (queue == null) return false;
        for (LogUploader uploader : queue.uploaders)
            if (uploader.service().equals(service)) return queue.add(record, uploader);
        return false;
    }

    /** Retry everything still waiting now, e.g. after fixing a key in Settings. */
    public static void retryNow() {
        UploadQueue queue = instance;
        if (queue == null) return;
        queue.worker.execute(() -> {
            queue.setupReported.clear();
            queue.db.execSQL("UPDATE upload_queue SET next_attempt = 0 WHERE state = 'pending'");
        });
        queue.kick();
    }

    public static void kickNow() {
        UploadQueue queue = instance;
        if (queue != null) queue.kick();
    }

    static String qsoKey(QSLRecord record) {
        return UploadReplies.qsoKey(record.getToCallsign(), record.getQso_date(), record.getTime_on(),
                record.getBandLength(), record.getMode());
    }

    private boolean add(QSLRecord record, LogUploader uploader) {
        ContentValues row = new ContentValues();
        row.put("service", uploader.service());
        row.put("qso_key", qsoKey(record));
        row.put("adif", ThirdPartyService.QSLRecordToADIF(record, ServiceType.Wavelog));
        row.put("created", System.currentTimeMillis());
        boolean added = db.insertWithOnConflict("upload_queue", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1;
        if (!added) LogExt.d(TAG, uploader.service() + " already has " + qsoKey(record));
        return added;
    }

    private void kick() {
        worker.execute(this::drain);
    }

    /** Runs on the worker thread only. */
    private void drain() {
        try {
            for (LogUploader uploader : uploaders) {
                if (uploader.enabled(AppContext.settings().getCurrent())) drain(uploader);
            }
        } catch (RuntimeException error) {
            LogExt.e(TAG, "Upload queue failed: " + error.getMessage());
        } finally {
            publishPending();
        }
    }

    /** Sends due QSOs in batches of 50 until none are left or the logbook stops accepting. */
    private void drain(LogUploader uploader) {
        while (drainBatch(uploader) == 50) publishPending(); // keep the Settings count moving
    }

    /** Returns how many QSOs it sent, or -1 if it stopped early (logbook down or setup problem). */
    private int drainBatch(LogUploader uploader) {
        long now = System.currentTimeMillis();
        int sent = 0;
        try (Cursor rows = db.rawQuery("SELECT id, adif, attempts, qso_key FROM upload_queue"
                        + " WHERE service = ? AND state = 'pending' AND next_attempt <= ? ORDER BY id LIMIT 50",
                new String[]{uploader.service(), String.valueOf(now)})) {
            while (rows.moveToNext()) {
                sent++;
                long id = rows.getLong(0);
                int attempts = rows.getInt(2) + 1;
                String qso = rows.getString(3);
                LogUploader.Outcome outcome;
                try {
                    outcome = uploader.upload(AppContext.settings().getCurrent(), rows.getString(1));
                } catch (IOException error) {
                    outcome = LogUploader.Outcome.retry(error.getMessage());
                }
                switch (outcome.kind) {
                    case DONE:
                        update(id, "done", attempts, 0, null);
                        setupReported.remove(uploader.service());
                        break;
                    case REJECTED:
                        update(id, "rejected", attempts, 0, outcome.detail);
                        ToastMessage.show(label(uploader) + " refused " + qso.split("\\|")[0] + ": " + outcome.detail);
                        break;
                    case SETUP:
                        // Every QSO would fail the same way: hold them all until the settings change.
                        db.execSQL("UPDATE upload_queue SET next_attempt = ?, last_error = ?"
                                        + " WHERE service = ? AND state = 'pending'",
                                new Object[]{now + SETUP_RETRY_MS, outcome.detail, uploader.service()});
                        if (setupReported.add(uploader.service()))
                            ToastMessage.show(label(uploader) + " upload paused: " + outcome.detail);
                        return -1;
                    default:
                        long backoff = Math.min(MAX_BACKOFF_MS, 30_000L << Math.min(attempts - 1, 10));
                        update(id, "pending", attempts, now + backoff, outcome.detail);
                        // The server or network is down: the next QSO would fail the same way.
                        return -1;
                }
            }
        }
        return sent;
    }

    /** Runs on the worker thread only: marks the QSOs Wavelog has from LoTW as confirmed. */
    private void syncConfirmations() {
        Settings settings = AppContext.settings().getCurrent();
        if (!uploaders.get(0).enabled(settings) || settings.wavelogStationId.trim().isEmpty()) return;
        try {
            ThirdPartyService.HttpResult reply = ThirdPartyService.exchange("POST",
                    ThirdPartyService.wavelogApi(settings.wavelogUrl) + "get_contacts_adif", "application/json",
                    WavelogConfirmations.request(settings.wavelogApiKey, settings.wavelogStationId)
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (!reply.ok()) {
                LogExt.i(TAG, "Wavelog confirmations: HTTP " + reply.code + " " + reply.body);
                return;
            }
            int changed = WavelogConfirmations.apply(db, reply.body);
            LogExt.i(TAG, "Wavelog confirmations: " + changed + " new");
            if (changed > 0)
                ToastMessage.show("Wavelog: " + changed + (changed == 1 ? " QSO" : " QSOs") + " confirmed by LoTW");
        } catch (IOException | org.json.JSONException | RuntimeException error) {
            LogExt.e(TAG, "Wavelog confirmations failed: " + error.getMessage());
        }
    }

    private void update(long id, String state, int attempts, long nextAttempt, String error) {
        ContentValues row = new ContentValues();
        row.put("state", state);
        row.put("attempts", attempts);
        row.put("next_attempt", nextAttempt);
        row.put("last_error", error);
        db.update("upload_queue", row, "id = ?", new String[]{String.valueOf(id)});
    }

    private void publishPending() {
        StringBuilder text = new StringBuilder();
        for (LogUploader uploader : uploaders) {
            try (Cursor count = db.rawQuery("SELECT COUNT(*) FROM upload_queue WHERE service = ? AND state = 'pending'",
                    new String[]{uploader.service()})) {
                int pending = count.moveToFirst() ? count.getInt(0) : 0;
                if (text.length() > 0) text.append(", ");
                text.append(label(uploader)).append(' ').append(pending);
            }
        }
        mutablePending.postValue(text.toString());
    }

    private static String label(LogUploader uploader) {
        return "wavelog".equals(uploader.service()) ? "Wavelog" : "QRZ";
    }
}
