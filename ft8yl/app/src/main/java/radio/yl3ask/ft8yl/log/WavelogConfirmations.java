package radio.yl3ask.ft8yl.log;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;

/**
 * Pulls LoTW confirmations from Wavelog into the local log. Wavelog's api/get_contacts_adif has no
 * "changed since" filter (its cursor is the QSO id, and a confirmation doesn't change that), so
 * every sync asks for all of the station's LoTW-confirmed QSOs; read-only keys are enough.
 */
final class WavelogConfirmations {
    private WavelogConfirmations() {}

    static String request(String key, String stationId) throws JSONException {
        String station = stationId.trim();
        return new JSONObject()
                .put("key", key.trim())
                .put("station_id", station.matches("\\d+") ? (Object) Long.parseLong(station) : station)
                .put("fetchfromid", 0)
                .put("qsl_filter", new JSONArray().put("lotw"))
                .toString();
    }

    /**
     * Marks the local QSOs the reply lists as LoTW confirmed, matched on call, date and start
     * minute (seconds and mode may differ, e.g. FT4 comes back as MFSK). Returns how many changed.
     */
    static int apply(SQLiteDatabase db, String reply) throws JSONException {
        JSONObject json = new JSONObject(reply);
        if (json.isNull("adif")) return 0;
        String adif = json.getString("adif");
        int header = adif.toLowerCase(Locale.ROOT).indexOf("<eoh>");
        if (header >= 0) adif = adif.substring(header + 5);

        ContentValues confirmed = new ContentValues();
        confirmed.put("isLotW_QSL", 1);
        int changed = 0;
        db.beginTransaction();
        try {
            for (String text : adif.split("(?i)<eor>")) {
                HashMap<String, String> qso = LogFileImport.parseOneRecord(text);
                String call = qso.get("CALL");
                String date = qso.get("QSO_DATE");
                String time = qso.get("TIME_ON");
                if (call == null || date == null || time == null || time.length() < 4) continue;
                if (!"Y".equalsIgnoreCase(qso.get("LOTW_QSL_RCVD"))) continue;
                String minute = time.substring(0, 4);
                changed += db.update("QSLTable", confirmed,
                        "call = ? AND qso_date = ? AND substr(time_on, 1, 4) = ? AND isLotW_QSL = 0",
                        new String[]{call, date, minute});
                db.update("QslCallsigns", confirmed,
                        "callsign = ? AND substr(startTime, 1, 13) = ? AND isLotW_QSL = 0",
                        new String[]{call, date + "-" + minute});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return changed;
    }
}
