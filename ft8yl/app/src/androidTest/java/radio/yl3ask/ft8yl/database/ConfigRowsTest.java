package radio.yl3ask.ft8yl.database;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.junit.Test;
import radio.yl3ask.ft8yl.settings.SettingsRepository;
import static org.junit.Assert.*;

public class ConfigRowsTest {
    private static SettingsRepository read(SQLiteDatabase db) {
        SettingsRepository repo = new SettingsRepository((key, value, secret) -> {
            assertFalse(secret);
            new DatabaseOpr.WriteConfig(db, key, value, null).doInBackground();
        });
        try (Cursor rows = db.rawQuery("SELECT KeyName, Value FROM config", null)) {
            while (rows.moveToNext()) repo.load(rows.getString(0), rows.getString(1));
        }
        return repo;
    }

    @Test public void existingConfigRowsSurviveEditsAndReload() {
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            db.execSQL("CREATE TABLE config (KeyName TEXT, Value TEXT)");
            db.execSQL("INSERT INTO config VALUES ('callsign','N0CALL'), ('civ','A2'),"
                    + " ('baudRate','9600'), ('spotPSK','0'), ('webPin','123456'), ('distanceUnit','mi')");
            SettingsRepository repo = read(db);
            assertEquals(0xa2, repo.getCurrent().civAddress);
            assertFalse(repo.getCurrent().pskReporter);
            assertTrue(repo.getCurrent().useMiles);
            repo.setMyMaidenheadGrid("KO26");
            repo.setBaudRate(19200);
            repo.setBaudRate(38400);
            repo.setUseMiles(false);
            assertEquals(repo.getCurrent(), read(db).getCurrent());
            try (Cursor rows = db.rawQuery("SELECT Value FROM config WHERE KeyName='webPin'", null)) {
                assertTrue(rows.moveToFirst());
                assertEquals("123456", rows.getString(0));
            }
        }
    }
}
