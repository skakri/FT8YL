package radio.yl3ask.ft8yl.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class WavelogConfirmationsTest {
    private SQLiteDatabase db;

    @Before public void setup() {
        db = SQLiteDatabase.create(null);
        db.execSQL("CREATE TABLE QSLTable (id INTEGER PRIMARY KEY AUTOINCREMENT, isLotW_QSL INTEGER DEFAULT 0,"
                + " call TEXT, qso_date TEXT, time_on TEXT)");
        db.execSQL("CREATE TABLE QslCallsigns (ID INTEGER PRIMARY KEY AUTOINCREMENT, isLotW_QSL INTEGER DEFAULT 0,"
                + " callsign TEXT, startTime TEXT)");
        qso("JA1XYZ", "20261217", "193000");
        qso("W1AW", "20261216", "150010");
    }

    @After public void teardown() {
        db.close();
    }

    private void qso(String call, String date, String time) {
        db.execSQL("INSERT INTO QSLTable(call, qso_date, time_on) VALUES(?,?,?)", new Object[]{call, date, time});
        db.execSQL("INSERT INTO QslCallsigns(callsign, startTime) VALUES(?,?)", new Object[]{call, date + "-" + time});
    }

    private int confirmed(String table, String callColumn, String call) {
        try (Cursor row = db.rawQuery("SELECT isLotW_QSL FROM " + table + " WHERE " + callColumn + "=?",
                new String[]{call})) {
            row.moveToFirst();
            return row.getInt(0);
        }
    }

    private static String reply(String adif) throws Exception {
        return new JSONObject().put("status", "successful").put("adif", adif).toString();
    }

    @Test public void lotwConfirmedQsosAreMarkedInBothTables() throws Exception {
        String adif = "Wavelog export\r\n<ADIF_VER:5>3.1.4\r\n<EOH>\r\n"
                + "<CALL:6>JA1XYZ\r\n<QSO_DATE:8>20261217\r\n<TIME_ON:6>193005\r\n<MODE:3>FT8\r\n"
                + "<LOTW_QSL_RCVD:1>Y\r\n<EOR>\r\n"
                + "<CALL:5>K1ABC\r\n<QSO_DATE:8>20261201\r\n<TIME_ON:6>120000\r\n<LOTW_QSL_RCVD:1>Y\r\n<EOR>\r\n";

        assertEquals(1, WavelogConfirmations.apply(db, reply(adif)));
        assertEquals(1, confirmed("QSLTable", "call", "JA1XYZ"));
        assertEquals(1, confirmed("QslCallsigns", "callsign", "JA1XYZ"));
        assertEquals(0, confirmed("QSLTable", "call", "W1AW"));
        // Already confirmed: nothing changes the second time.
        assertEquals(0, WavelogConfirmations.apply(db, reply(adif)));
    }

    @Test public void qsosNotConfirmedByLotwAreLeftAlone() throws Exception {
        String adif = "<EOH><CALL:4>W1AW<QSO_DATE:8>20261216<TIME_ON:6>150010<LOTW_QSL_RCVD:1>N<EOR>";
        assertEquals(0, WavelogConfirmations.apply(db, reply(adif)));
        assertEquals(0, confirmed("QSLTable", "call", "W1AW"));
    }

    @Test public void emptyExportChangesNothing() throws Exception {
        String empty = new JSONObject().put("status", "successful").put("adif", JSONObject.NULL)
                .put("exported_qsos", 0).toString();
        assertEquals(0, WavelogConfirmations.apply(db, empty));
    }

    @Test public void requestAsksForLotwConfirmationsOfTheStation() throws Exception {
        JSONObject request = new JSONObject(WavelogConfirmations.request(" key1 ", "3"));
        assertEquals("key1", request.getString("key"));
        assertEquals(3, request.getLong("station_id"));
        assertEquals(0, request.getLong("fetchfromid"));
        assertEquals("lotw", request.getJSONArray("qsl_filter").getString(0));
        assertTrue(request.getJSONArray("qsl_filter").length() == 1);
    }
}
