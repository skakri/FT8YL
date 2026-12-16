package radio.yl3ask.ft8yl;

import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.junit.Test;
import radio.yl3ask.ft8yl.settings.Settings;
import radio.yl3ask.ft8yl.settings.SettingsRepository;
import static org.junit.Assert.*;

public class SettingsRepositoryTest {
    /** The config table as the repository writes it, last write per key. */
    private static final class Table implements SettingsRepository.Store {
        final Map<String, String> rows = new LinkedHashMap<>();
        final List<String> secrets = new ArrayList<>();
        int writes;
        @Override public synchronized void write(String key, String value, boolean secret) {
            rows.put(key, value);
            if (secret) secrets.add(key);
            writes++;
        }
    }

    @Test public void defaultsMatchAFreshInstall() {
        Settings fresh = new SettingsRepository((k, v, s) -> fail("loading wrote " + k)).getCurrent();
        assertTrue(fresh.pskReporter);
        assertFalse(fresh.wavelog || fresh.qrz || fresh.saveDecodes || fresh.saveSwlQsos);
        assertEquals("", fresh.wavelogUrl + fresh.wavelogApiKey + fresh.wavelogStationId + fresh.qrzApiKey);
        assertEquals(0, fresh.wavelogUploadPeriod + fresh.qrzUploadPeriod);
    }

    @Test public void savedRowsRoundTrip() {
        Table table = new Table();
        SettingsRepository first = new SettingsRepository(table);
        first.setPskReporter(false);
        first.setWavelog(true);
        first.setWavelogUrl(" https://log.example/ ");
        first.setWavelogApiKey(" key ");
        first.setWavelogStationId("3");
        first.setWavelogUploadPeriod(2);
        first.setQrz(true);
        first.setQrzApiKey("QRZ-KEY");
        first.setQrzUploadPeriod(3);
        first.setSaveDecodes(true);
        first.setSaveSwlQsos(true);
        assertEquals(java.util.Arrays.asList("wavelogApiKey", "qrzApiKey"), table.secrets);
        assertEquals("1", table.rows.get("saveSWLQSO"));
        assertEquals("0", table.rows.get("spotPSK"));
        assertEquals("https://log.example/", table.rows.get("wavelogUrl"));

        SettingsRepository next = new SettingsRepository((k, v, s) -> fail("loading wrote " + k));
        for (Map.Entry<String, String> row : table.rows.entrySet()) assertTrue(row.getKey(), next.load(row.getKey(), row.getValue()));
        assertEquals(first.getCurrent(), next.getCurrent());
    }

    @Test public void oldRowsKeepTheirMeaning() {
        SettingsRepository repository = new SettingsRepository((k, v, s) -> fail("loading wrote " + k));
        assertTrue(repository.load("SAVESWL", "1")); // keys were matched ignoring case
        assertTrue(repository.load("wavelogUploadOpt", "7")); // out of range: as before, 0
        assertTrue(repository.load("qrzUploadOpt", " 2 "));
        assertTrue(repository.load("spotPSK", ""));
        assertFalse(repository.load("webPin", "123456"));
        Settings loaded = repository.getCurrent();
        assertTrue(loaded.saveDecodes);
        assertEquals(0, loaded.wavelogUploadPeriod);
        assertEquals(2, loaded.qrzUploadPeriod);
        assertFalse(loaded.pskReporter);
    }

    @Test public void concurrentEditsLoseNothing() throws Exception {
        Table table = new Table();
        SettingsRepository repository = new SettingsRepository(table);
        int threads = 8, rounds = 500;
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int id = t;
            Thread worker = new Thread(() -> {
                try { start.await(); } catch (InterruptedException e) { return; }
                for (int i = 0; i < rounds; i++) {
                    // Every thread fights over one key and owns another.
                    repository.setWavelogStationId(id + ":" + i);
                    if (id == 0) repository.setQrzApiKey("q" + i);
                    if (id == 1) repository.setWavelogUploadPeriod(i % 4);
                    if (id == 2) repository.setSaveDecodes(i % 2 == 0);
                    if (id == 3) repository.setWavelogUrl("u" + i);
                }
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) worker.join();
        Settings last = repository.getCurrent();
        assertEquals("q" + (rounds - 1), last.qrzApiKey);
        assertEquals((rounds - 1) % 4, last.wavelogUploadPeriod);
        assertFalse(last.saveDecodes);
        assertEquals("u" + (rounds - 1), last.wavelogUrl);
        // The saved row and the snapshot agree on the contested key: one write per change, in order.
        assertEquals(last.wavelogStationId, table.rows.get("wavelogStationId"));
        assertEquals(threads * rounds + 4 * rounds, table.writes);
    }

    @Test public void volumeRestoresAndOnlyEditsSave() {
        assertEquals(0.8f, new SettingsRepository((k, v, s) -> fail()).getCurrent().volume, 0f); // first launch
        Table table = new Table();
        SettingsRepository repository = new SettingsRepository(table);
        assertTrue(repository.load("volumeValue", "35"));
        assertEquals(0.35f, repository.getCurrent().volume, 1e-6f);
        assertEquals("restoring saved a value", 0, table.writes);
        repository.load("volumeValue", "");
        assertEquals(0.8f, repository.getCurrent().volume, 0f);
        repository.load("volumeValue", "loud");
        assertEquals(0.8f, repository.getCurrent().volume, 0f);
        repository.setVolumePercent(42);
        assertEquals("42", table.rows.get("volumeValue"));
        assertEquals(0.42f, repository.getCurrent().volume, 1e-6f);
        repository.setVolumePercent(150);
        assertEquals("100", table.rows.get("volumeValue"));
        assertEquals(2, table.writes);
    }

    @Test public void secretsSurviveEncryption() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String stored = EncryptionUtil.encryptPassword("API-KEY", context);
        assertNotEquals("API-KEY", stored);
        assertEquals("API-KEY", EncryptionUtil.decryptPassword(stored, context));
    }
}
