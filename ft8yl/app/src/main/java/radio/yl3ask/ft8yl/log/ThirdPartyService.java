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
import org.osmdroid.tileprovider.modules.DatabaseFileArchive;

/* JADX INFO: loaded from: classes15.dex */
enum ServiceType { Cloudlog, QRZ }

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

    private static String QSLRecordToADIF(QSLRecord qslRecord, ServiceType serv) {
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
            if (serv == ServiceType.Cloudlog || serv == ServiceType.QRZ) {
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

    public static void UploadToCloudLog(QSLRecord qslRecord) {
        String logStr = QSLRecordToADIF(qslRecord, ServiceType.Cloudlog);
        Log.d(TAG, logStr);
        String address = GeneralVariables.getCloudlogServerAddress();
        if (!address.endsWith("/")) {
            address = address + "/";
        }
        HashMap<String, String> json = new HashMap<>();
        json.put(DatabaseFileArchive.COLUMN_KEY, GeneralVariables.getCloudlogServerApiKey());
        json.put("station_profile_id", GeneralVariables.getCloudlogStationID());
        json.put("type", "adif");
        json.put("string", logStr);
        JSONStringer js = new JSONStringer();
        try {
            String result = js.object().key(DatabaseFileArchive.COLUMN_KEY).value(GeneralVariables.getCloudlogServerApiKey()).key("station_profile_id").value(GeneralVariables.getCloudlogStationID()).key("type").value("adif").key("string").value(logStr).endObject().toString();
            String clRes = sendPostRequest(address + "api/qso/", result);
            Log.d(TAG, "Updated to Cloudlog successfully. result:" + clRes);
        } catch (Exception k) {
            Log.d(TAG, k.toString());
        }
    }

    public static boolean CheckCloudlogConnection() {
        String address = GeneralVariables.getCloudlogServerAddress();
        String apiKey = GeneralVariables.getCloudlogServerApiKey();
        if (!address.endsWith("/")) {
            address = address + "/";
        }
        try {
            String url = address + "api/auth/" + apiKey;
            Log.d(TAG, "URL: " + url);
            String result = sendGetRequest(url);
            Log.d(TAG, result);
            if (!result.equals("<auth><status>Valid</status><rights>rw</rights></auth>")) {
                return false;
            }
            return true;
        } catch (Exception e) {
            Log.d(TAG, e.toString());
            return false;
        }
    }

    public static boolean CheckQRZConnection() {
        String apiKey = GeneralVariables.getQrzApiKey();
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

    public static String sendPostRequest1(String urlString, String formParams) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded");
            conn.setRequestProperty(HttpHeaders.USER_AGENT, GeneralVariables.APP_NAME + "/" + GeneralVariables.VERSION);
            conn.setDoOutput(true);
            OutputStream os = conn.getOutputStream();
            try {
                os.write(formParams.getBytes("UTF-8"));
                os.flush();
                if (os != null) {
                    os.close();
                }
                int responseCode = conn.getResponseCode();
                if (responseCode == 200) {
                    BufferedReader reader2 = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    StringBuilder response = new StringBuilder();
                    while (true) {
                        String line = reader2.readLine();
                        if (line == null) {
                            break;
                        }
                        response.append(line);
                    }
                    String string = response.toString();
                    if (conn != null) {
                        conn.disconnect();
                    }
                    reader2.close();
                    return string;
                }
                throw new Exception("HTTP request failed with response code: " + responseCode);
            } catch (Throwable th) {
                if (os != null) {
                    try {
                        os.close();
                    } catch (Throwable th2) {
                        th.addSuppressed(th2);
                    }
                }
                throw th;
            }
        } catch (Throwable th3) {
            if (conn != null) {
                conn.disconnect();
            }
            if (0 != 0) {
                reader.close();
            }
            throw th3;
        }
    }

    public static void UploadToQRZ(QSLRecord qslRecord) {
        String result_desc = "Upload to QRZ failed";
        Exception k;
        String logStr = QSLRecordToADIF(qslRecord, ServiceType.QRZ);
        Log.d(TAG, logStr);
        String apikey = GeneralVariables.getQrzApiKey();
        new HashMap();
        String url = String.format("https://logbook.qrz.com/api", new Object[0]);
        Log.d(TAG, "URL=" + url);
        new JSONStringer();
        try {
            String result = "KEY=" + java.net.URLEncoder.encode(apikey, "UTF-8") + "&ACTION=INSERT&ADIF=" + java.net.URLEncoder.encode(logStr, "UTF-8");
            try {
                try {
                    Log.d(TAG, "Uploading contact to QRZ");
                    LogExt.d(TAG, TAG + "➡️ " + result.replaceAll("(?<=KEY=)[^&]*", "{HiddenForProtectYourkey}").replace("<", "&lt;").replace(">", "&gt;"));
                    String result2 = sendPostRequest1(url, result);
                    LogExt.d(TAG, TAG + " ⬅️" + result2.replaceAll("(?<=KEY=)[^&]*", "{HiddenForProtectYourkey}").replace("<", "&lt;").replace(">", "&gt;"));
                    HashMap<String, String> status = new HashMap<>();
                    String[] strArrSplit = result2.split("&");
                    int length = strArrSplit.length;
                    int i = 0;
                    while (i < length) {
                        String s = strArrSplit[i];
                        String[] split = s.split("=");
                        if (split.length > 1) {
                            status.put(split[0], split[1]);
                            Log.d(TAG, split[0] + "=" + split[1] + "\n");
                        }
                        i++;
                        strArrSplit = strArrSplit;
                    }
                    if (status.get("RESULT").equals("OK")) {
                        result_desc = String.format("Updated to QRZ successfully. result: %s", result2);
                    } else {
                        String result_desc2 = String.format("Updated to QRZ fail!!. result: %s", result2);
                        result_desc = result_desc2;
                    }
                    String result_desc3 = TAG;
                    Log.d(result_desc3, "Resu:" + result_desc);
                } catch (Exception e) {
                    k = e;
                    Log.d(TAG, "Exception!!");
                    Log.d(TAG, k.toString());
                    result_desc = String.format("Updated to QRZ fail!!. result: %s", k.toString());
                }
            } catch (Exception e2) {
                k = e2;
            }
        } catch (Exception e3) {
            k = e3;
        }
        ToastMessage.show(result_desc);
    }

    public static long convertToUnixTimestamp(String dateTimeString) {
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyyMMddHHmmss");
        dateFormat.setTimeZone(TimeZone.getTimeZone("GMT"));
        try {
            Date date = dateFormat.parse(dateTimeString);
            return date.getTime();
        } catch (ParseException e) {
            System.err.println("解析日期時間失敗: " + e.getMessage());
            return -1L;
        }
    }

    public boolean UploadToQRZwithOpt() {
        Cursor cursor;
        // qso_date is stored in UTC, so "today" must be the UTC date too.
        String todayDate = radio.yl3ask.ft8yl.timer.UtcTimer.getYYYYMMDD(radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime());
        switch (GeneralVariables.qrzUploadOpt) {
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
        if (cursor == null) return false;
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
                String FrequencyStr = cursor.getString(cursor.getColumnIndexOrThrow("freq"));
                Double Frequency = Double.valueOf(cursor.getDouble(cursor.getColumnIndexOrThrow("freq")));
                QSLRecord qslRecord = new QSLRecord(startTime, endTime, myCallsign, myMaidenGrid, toCallsign, toMaidenGrid, sendReport, receivedReport, mode, (long) (Frequency.doubleValue() * 1000000.0d), 1972);
                ToastMessage.show("*Upload " + myCallsign + " " + toCallsign + " " + FrequencyStr);
                UploadToQRZ(qslRecord);
              } catch (RuntimeException rowError) {
                LogExt.e(TAG, "QRZ upload skipped a QSO row: " + rowError.getMessage());
              }
            } while (cursor.moveToNext());
        }
        } finally {
            cursor.close();
        }
        return true;
    }

    public static String sendPostRequest(String url, String json) throws IOException {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL urlObj = new URL(url);
            conn = (HttpURLConnection) urlObj.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty(HttpHeaders.CONTENT_TYPE, "application/json");
            conn.setRequestProperty(HttpHeaders.USER_AGENT, GeneralVariables.APP_NAME + "/" + GeneralVariables.VERSION);
            OutputStream os = conn.getOutputStream();
            os.write(json.getBytes());
            os.flush();
            int responseCode = conn.getResponseCode();
            if (responseCode == 200 || responseCode == 201) {
                reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder response = new StringBuilder();
                while (true) {
                    String line = reader.readLine();
                    if (line == null) {
                        break;
                    }
                    response.append(line);
                }
                String string = response.toString();
                if (conn != null) {
                    conn.disconnect();
                }
                reader.close();
                return string;
            }
            if (conn != null) {
                conn.disconnect();
            }
            if (0 != 0) {
                reader.close();
                return null;
            }
            return null;
        } catch (Throwable th) {
            if (conn != null) {
                conn.disconnect();
            }
            if (reader != null) {
                reader.close();
            }
            throw th;
        }
    }

    public static String sendGetRequest(String url) throws IOException {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL urlObj = new URL(url);
            conn = (HttpURLConnection) urlObj.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty(HttpHeaders.CONTENT_TYPE, "application/json");
            int responseCode = conn.getResponseCode();
            if (responseCode == 200) {
                reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder response = new StringBuilder();
                while (true) {
                    String line = reader.readLine();
                    if (line == null) {
                        break;
                    }
                    response.append(line);
                }
                String string = response.toString();
                if (conn != null) {
                    conn.disconnect();
                }
                reader.close();
                return string;
            }
            if (conn != null) {
                conn.disconnect();
            }
            if (0 != 0) {
                reader.close();
                return null;
            }
            return null;
        } catch (Throwable th) {
            if (conn != null) {
                conn.disconnect();
            }
            if (reader != null) {
                reader.close();
            }
            throw th;
        }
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
