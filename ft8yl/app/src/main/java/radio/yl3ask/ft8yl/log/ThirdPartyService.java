package radio.yl3ask.ft8yl.log;

import android.database.Cursor;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.LogExt;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.ui.ToastMessage;
import com.google.common.net.HttpHeaders;
import java.util.TimeZone;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import org.json.JSONStringer;

/* JADX INFO: loaded from: classes15.dex */
enum ServiceType { Wavelog, QRZ }

public class ThirdPartyService {
    public static String TAG = "ThirdPartyService";
    public static final DecimalFormat freq_df;
    private MainViewModel mainViewModel;

    static {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.US);
        symbols.setDecimalSeparator('.');
        freq_df = new DecimalFormat("0.######", symbols);
    }

    public ThirdPartyService(MainViewModel mainViewModel) {
        this.mainViewModel = mainViewModel;
    }

    static String QSLRecordToADIF(QSLRecord qslRecord, ServiceType serv) {
        StringBuilder logStr = new StringBuilder();
        logStr.append(String.format("<call:%d>%s", Integer.valueOf(qslRecord.getToCallsign().length()), qslRecord.getToCallsign()));
        if (qslRecord.getMyCallsign() != null) {
            logStr.append(String.format("<station_callsign:%d>%s", Integer.valueOf(qslRecord.getMyCallsign().length()), qslRecord.getMyCallsign()));
        }
        if (qslRecord.getQso_date() != null) {
            logStr.append(String.format("<qso_date:%d>%s", Integer.valueOf(qslRecord.getQso_date().length()), qslRecord.getQso_date()));
        }
        if (qslRecord.getTime_on() != null) {
            logStr.append(String.format("<time_on:%d>%s", Integer.valueOf(qslRecord.getTime_on().length()), qslRecord.getTime_on()));
        }
        if (qslRecord.getTime_off() != null) {
            logStr.append(String.format("<time_off:%d>%s", Integer.valueOf(qslRecord.getTime_off().length()), qslRecord.getTime_off()));
        }
        if (qslRecord.getBandLength() != null) {
            logStr.append(String.format("<band:%d>%s", Integer.valueOf(qslRecord.getBandLength().length()), qslRecord.getBandLength()));
        }
        if (String.valueOf(qslRecord.getBandFreq()) != null) {
            String freq = "";
            Log.d(TAG, String.valueOf(qslRecord.getBandFreq()));
            if (serv == ServiceType.Wavelog || serv == ServiceType.QRZ) {
                double i = qslRecord.getBandFreq() / 1000000.0d;
                freq = freq_df.format(i);
            }
            logStr.append(String.format("<freq:%d>%s", Integer.valueOf(freq.length()), freq));
        }
        String freq2 = qslRecord.getMode();
        if (freq2 != null) {
            logStr.append(String.format("<mode:%d>%s", Integer.valueOf(qslRecord.getMode().length()), qslRecord.getMode()));
        }
        if (String.valueOf(qslRecord.getSendReport()) != null) {
            logStr.append(String.format("<rst_sent:%d>%s", Integer.valueOf(String.valueOf(qslRecord.getSendReport()).length()), String.valueOf(qslRecord.getSendReport())));
        }
        if (String.valueOf(qslRecord.getReceivedReport()) != null) {
            logStr.append(String.format("<rst_rcvd:%d>%s", Integer.valueOf(String.valueOf(qslRecord.getReceivedReport()).length()), String.valueOf(qslRecord.getReceivedReport())));
        }
        if (qslRecord.getToMaidenGrid() != null) {
            logStr.append(String.format("<gridsquare:%d>%s", Integer.valueOf(qslRecord.getToMaidenGrid().length()), qslRecord.getToMaidenGrid()));
        }
        if (qslRecord.getMyMaidenGrid() != null) {
            logStr.append(String.format("<my_gridsquare:%d>%s", Integer.valueOf(qslRecord.getMyMaidenGrid().length()), qslRecord.getMyMaidenGrid()));
        }
        String comment = qslRecord.getComment();
        logStr.append(String.format("<comment:%d>%s<eor>\n", Integer.valueOf(comment.length()), comment));
        return logStr.toString();
    }

    /**
     * Wavelog's API root for the configured server: accepts "https://log.example.org",
     * a trailing slash, or a pasted ".../index.php", and always goes through index.php so it
     * works with or without URL rewriting.
     */
    static String wavelogApi(String serverUrl) {
        String base = serverUrl == null ? "" : serverUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.endsWith("/index.php")) base = base.substring(0, base.length() - "/index.php".length());
        return base + "/index.php/api/";
    }

    /** Null if the API key is valid with write access, otherwise what is wrong. */
    public static String checkWavelogConnection() {
        radio.yl3ask.ft8yl.settings.Settings settings = radio.yl3ask.ft8yl.AppContext.settings().getCurrent();
        String url = settings.wavelogUrl;
        String key = settings.wavelogApiKey;
        if (url == null || url.trim().isEmpty()) return "no server URL";
        if (key == null || key.trim().isEmpty()) return "no API key";
        try {
            String reply = sendGetRequest(wavelogApi(url) + "auth/" + java.net.URLEncoder.encode(key.trim(), "UTF-8"));
            if (!reply.contains("<status>Valid</status>")) return "API key not accepted";
            if (!reply.contains("<rights>rw</rights>")) return "API key is read-only";
            return null;
        } catch (Exception error) {
            return error.getMessage();
        }
    }

    public static boolean CheckQRZConnection() {
        String apiKey = radio.yl3ask.ft8yl.AppContext.settings().getCurrent().qrzApiKey;
        try {
            String url = "https://logbook.qrz.com/api?KEY=" + apiKey + "&ACTION=STATUS";
            String result = sendGetRequest(url);
            HashMap<String, String> status = new HashMap<>();
            for (String s : result.split("&")) {
                String[] split = s.split("=");
                if (split.length > 1) {
                    status.put(split[0], split[1]);
                }
            }
            Log.d(TAG, status.toString());
            ToastMessage.show(status.toString());
            return status.get("RESULT").equals("OK");
        } catch (Exception e) {
            Log.d(TAG, e.toString());
            return false;
        }
    }

    public static String sendPostRequest1(String urlString, String formParams) throws IOException {
        return request("POST", urlString, "application/x-www-form-urlencoded",
                formParams.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Status code and body of one HTTP exchange (the error body for non-2xx). */
    static final class HttpResult {
        final int code;
        final String body;
        HttpResult(int code, String body) { this.code = code; this.body = body; }
        boolean ok() { return code / 100 == 2; }
    }

    /** One HTTP exchange with timeouts, so an upload cannot hang forever. Throws only on I/O failure. */
    static HttpResult exchange(String method, String url, String contentType, byte[] body) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(20_000);
            conn.setRequestMethod(method);
            conn.setRequestProperty(HttpHeaders.CONTENT_TYPE, contentType);
            conn.setRequestProperty(HttpHeaders.USER_AGENT, GeneralVariables.APP_NAME + "/" + GeneralVariables.VERSION);
            if (body != null) {
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) { os.write(body); }
            }
            int code = conn.getResponseCode();
            java.io.InputStream stream = code / 100 == 2 ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder response = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream,
                        java.nio.charset.StandardCharsets.UTF_8))) {
                    for (String line; (line = reader.readLine()) != null; ) response.append(line);
                }
            }
            return new HttpResult(code, response.toString());
        } finally {
            conn.disconnect();
        }
    }

    /** Like exchange(), but a non-2xx reply throws. */
    private static String request(String method, String url, String contentType, byte[] body) throws IOException {
        HttpResult result = exchange(method, url, contentType, body);
        if (!result.ok()) throw new IOException("HTTP request failed with response code: " + result.code);
        return result.body;
    }

    public static long convertToUnixTimestamp(String dateTimeString) {
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyyMMddHHmmss");
        dateFormat.setTimeZone(TimeZone.getTimeZone("GMT"));
        try {
            Date date = dateFormat.parse(dateTimeString);
            return date.getTime();
        } catch (ParseException e) {
            System.err.println("Failed to parse date/time: " + e.getMessage());
            return -1L;
        }
    }

    /**
     * Queues the logged QSOs of a period (0 today, 1 this month, 2 this year, 3 all) for one
     * logbook. QSOs it already confirmed are skipped, and anything the logbook already has comes
     * back as a duplicate and counts as done, so this is safe to repeat. Returns how many were
     * newly queued, or -1 if the log could not be read.
     */
    public int queueLoggedQsos(String service, int period) {
        Cursor cursor;
        // qso_date is stored in UTC, so "today" must be the UTC date too.
        String todayDate = radio.yl3ask.ft8yl.timer.UtcTimer.getYYYYMMDD(radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime());
        switch (period) {
            case 1:
                cursor = this.mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable \nWHERE (SUBSTR(qso_date,1,6)=?) order by qso_date desc", new String[]{todayDate.substring(0, 6)});
                break;
            case 2:
                cursor = this.mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable \nWHERE (SUBSTR(qso_date,1,4)=?) order by qso_date desc", new String[]{todayDate.substring(0, 4)});
                break;
            case 3:
                cursor = this.mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable \n order by qso_date desc", null);
                break;
            default:
                cursor = this.mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable \nWHERE (SUBSTR(qso_date,1,8)=?)", new String[]{todayDate});
                break;
        }
        if (cursor == null) return -1;
        int queued = 0;
        try {
        if (cursor.moveToFirst()) {
            do {
              // One bad imported row (e.g. no RST) must not end the upload or crash the app.
              try {
                String myCallsign = cursor.getString(cursor.getColumnIndexOrThrow("station_callsign"));
                String qso_date = cursor.getString(cursor.getColumnIndexOrThrow("qso_date"));
                String time_on = cursor.getString(cursor.getColumnIndexOrThrow("time_on"));
                String dateTime_time_on = qso_date + time_on;
                Log.d(TAG, "#startTime " + dateTime_time_on);
                long startTime = convertToUnixTimestamp(dateTime_time_on);
                String qso_date_off = cursor.getString(cursor.getColumnIndexOrThrow("qso_date_off"));
                String time_off = cursor.getString(cursor.getColumnIndexOrThrow("time_off"));
                String dateTime_time_off = qso_date_off + time_off;
                Log.d(TAG, "#endTime " + dateTime_time_off);
                long endTime = convertToUnixTimestamp(dateTime_time_off);
                String toCallsign = cursor.getString(cursor.getColumnIndexOrThrow(NotificationCompat.CATEGORY_CALL));
                String myMaidenGrid = cursor.getString(cursor.getColumnIndexOrThrow("my_gridsquare"));
                String toMaidenGrid = cursor.getString(cursor.getColumnIndexOrThrow("gridsquare"));
                String rst_sent = cursor.getString(cursor.getColumnIndexOrThrow("rst_sent"));
                int sendReport = Integer.parseInt(rst_sent);
                String rst_rcvd = cursor.getString(cursor.getColumnIndexOrThrow("rst_rcvd"));
                int receivedReport = Integer.parseInt(rst_rcvd);
                String mode = cursor.getString(cursor.getColumnIndexOrThrow("mode"));
                cursor.getLong(cursor.getColumnIndexOrThrow("band"));
                Double Frequency = Double.valueOf(cursor.getDouble(cursor.getColumnIndexOrThrow("freq")));
                QSLRecord qslRecord = new QSLRecord(startTime, endTime, myCallsign, myMaidenGrid, toCallsign, toMaidenGrid, sendReport, receivedReport, mode, (long) (Frequency.doubleValue() * 1000000.0d), 1972);
                if (UploadQueue.enqueue(qslRecord, service)) queued++;
              } catch (RuntimeException rowError) {
                LogExt.e(TAG, service + " upload skipped a QSO row: " + rowError.getMessage());
              }
            } while (cursor.moveToNext());
        }
        } finally {
            cursor.close();
        }
        UploadQueue.kickNow();
        return queued;
    }

    public static String sendPostRequest(String url, String json) throws IOException {
        return request("POST", url, "application/json", json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static String sendGetRequest(String url) throws IOException {
        return request("GET", url, "application/json", null);
    }

    public static String packetToHex(DatagramPacket packet) {
        byte[] data = packet.getData();
        int length = packet.getLength();
        StringBuilder hexString = new StringBuilder(length * 2);
        for (int i = 0; i < length; i++) {
            String hex = Integer.toHexString(data[i] & 255);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
            hexString.append(" ");
        }
        return hexString.toString().toUpperCase().trim();
    }
}
