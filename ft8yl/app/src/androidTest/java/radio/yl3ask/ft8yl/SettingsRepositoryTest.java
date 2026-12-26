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

    @Test
    public void theWatchdogIsNeverOffAndAtMostFifteenMinutes() {
        Table table = new Table();
        SettingsRepository repo = new SettingsRepository(table);
        assertEquals(180_000, repo.getCurrent().launchSupervision);
        String[][] saved = {{"0", "180000"}, {"-5", "180000"}, {"", "180000"}, {"soon", "180000"}, // off, or nonsense
                {"300000", "300000"}, {"900000", "900000"}, {"1800000", "900000"}, {"5700000", "900000"},
                {"9999999999", "900000"}, {"1", "60000"}, {" 600000 ", "600000"}};
        for (String[] row : saved) {
            repo.load("launchSupervision", row[0]);
            assertEquals("saved " + row[0], Integer.parseInt(row[1]), repo.getCurrent().launchSupervision);
        }
        repo.setLaunchSupervision(0);
        assertEquals("180000", table.rows.get("launchSupervision"));
        repo.setLaunchSupervision(1_800_000);
        assertEquals("900000", table.rows.get("launchSupervision"));
    }

    @Test public void defaultsMatchAFreshInstall() {
        Settings fresh = new SettingsRepository((k, v, s) -> fail("loading wrote " + k)).getCurrent();
        assertTrue(fresh.pskReporter && fresh.mapSpots && fresh.keepSpots);
        assertTrue(fresh.autoAfNoiseFloor);
        assertFalse(fresh.wavelog || fresh.qrz || fresh.saveDecodes || fresh.saveSwlQsos);
        assertEquals("", fresh.wavelogUrl + fresh.wavelogApiKey + fresh.wavelogStationId + fresh.qrzApiKey);
        assertEquals(0, fresh.wavelogUploadPeriod + fresh.qrzUploadPeriod);
    }

    @Test public void savedRowsRoundTrip() {
        Table table = new Table();
        SettingsRepository first = new SettingsRepository(table);
        first.setPskReporter(false);
        first.setMapSpots(false);
        first.setKeepSpots(false);
        first.setAutoAfNoiseFloor(false);
        assertFalse(first.getCurrent().autoAfNoiseFloor);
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
        assertEquals("0", table.rows.get("tracker_map_spots"));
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
                    if (id == 4) repository.setMyCallsign("A" + i);
                    if (id == 5) repository.setBaudRate(9600 + i);
                    if (id == 6) repository.setPttDelay(i % 100);
                    if (id == 7) repository.setConnectMode(i % 3);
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
        assertEquals(threads * rounds + 8 * rounds, table.writes);
        assertEquals("A" + (rounds - 1), last.myCallsign);
        assertEquals(9600 + rounds - 1, last.baudRate);
        assertEquals((rounds - 1) % 100, last.pttDelay);
        assertEquals((rounds - 1) % 3, last.connectMode);
        assertEquals(last, restore(table));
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

    private static Settings restore(Table table) {
        SettingsRepository reader = new SettingsRepository((k, v, s) -> fail("loading wrote " + k));
        table.rows.forEach((key, value) -> assertTrue(key, reader.load(key, value)));
        return reader.getCurrent();
    }

    @Test public void stationRigAndOperatingEditsRoundTripTogether() {
        Table table = new Table();
        SettingsRepository repo = new SettingsRepository(table);
        repo.setQrzApiKey("log-key");
        repo.setMyCallsign("N0CALL/P");
        repo.setMyMaidenheadGrid("KO26AB12");
        repo.setGpsPrecision(1);
        repo.setAntenna("Dipole");
        repo.setToModifier("DX");
        repo.setSotamat("TEST");
        Settings before = repo.getSettings().getValue();
        assertEquals("KO26AB", before.displayGrid());
        assertEquals("KO26", before.grid4());
        repo.selectRig(7, "IC-705", 3, 0xa4, 115200);
        repo.setControlMode(2);
        repo.setConnectMode(1);
        repo.setBtName("device");
        repo.setSerialDataBits(7);
        repo.setSerialParity(2);
        repo.setSerialStopBits(2);
        repo.setIcomIp("192.0.2.1");
        repo.setIcomUdpPort(50100);
        repo.setIcomUserName("user");
        repo.setIcomPassword("pass");
        repo.setFlexMaxRfPower(50);
        repo.setFlexMaxTunePower(20);
        repo.setSynFrequency(true);
        repo.editTransmitDelay("750");
        repo.setPttDelay(90);
        repo.setLaunchSupervision(600_000);
        repo.setNoReplyLimit(3);
        assertTrue(repo.getCurrent().stopAfterContact);
        repo.setStopAfterContact(false);
        assertFalse(repo.getCurrent().huntCallsCq);
        assertTrue(repo.getCurrent().callFirst);
        assertFalse(repo.getCurrent().contestMode);
        repo.setContestMode(true);
        repo.setCallFirst(false);
        repo.setHuntCallsCq(true);
        repo.setAutoFollowCQ(true);
        repo.setAutoFollowCQOrder(6);
        repo.setQsoFilterOpt(2);
        repo.setDeepDecodeMode(2);
        repo.setSwrAlcAlert(false);
        repo.setAudioSampleRate(48000);
        repo.setSimpleCallItemMode(true);
        repo.setVibrateOn73(false);
        repo.setUseMiles(true);
        assertEquals("A4", table.rows.get("civ"));
        assertEquals("mi", table.rows.get("distanceUnit"));
        assertEquals("1", table.rows.get("callingAutoFollowCQ"));
        assertEquals("0", table.rows.get("stopAfterContact"));
        assertEquals("1", table.rows.get("huntCallsCq"));
        assertEquals("0", table.rows.get("callFirst"));
        assertEquals("1", table.rows.get("contestMode"));
        assertEquals("0", table.rows.get("vibrate73"));
        assertEquals(0, before.connectMode);
        assertEquals(1, repo.getSettings().getValue().connectMode);
        assertEquals(500, before.transmitDelay);
        assertEquals(repo.getCurrent(), restore(table));
        repo.resetSerialFormat();
        Settings reset = restore(table);
        assertEquals(8, reset.serialDataBits);
        assertEquals(1, reset.serialStopBits);
        assertEquals(0, reset.serialParity);
        assertEquals("log-key", reset.qrzApiKey);
        assertEquals(115200, reset.baudRate);
        assertEquals("N0CALL/P", reset.myCallsign);
    }

    @Test public void oldRowsAndMissingValuesKeepLegacyDefaults() {
        SettingsRepository repo = new SettingsRepository((k, v, s) -> fail("loading wrote " + k));
        repo.load("CALLSIGN", "N0CALL");
        repo.load("audioBits", "0");
        repo.load("icomIp", "");
        repo.load("icomPort", "");
        repo.load("civ", "zz");
        repo.load("transDelay", "10000");
        repo.load("qsoFilterOpt", "7");
        repo.load("cqOrderOpt", " 6 ");
        repo.load("model", "27");
        repo.resolveRig(4, 8);
        Settings saved = repo.getCurrent();
        assertEquals("N0CALL", saved.myCallsign);
        assertEquals("", saved.grid4());
        assertFalse(saved.audioOutput32Bit);
        assertEquals("255.255.255.255", saved.icomIp);
        assertEquals(50001, saved.icomUdpPort);
        assertEquals(0xa4, saved.civAddress);
        assertEquals(500, saved.transmitDelay);
        assertEquals(180000, saved.launchSupervision);
        assertEquals(0, saved.qsoFilterOpt);
        assertEquals(6, saved.autoFollowCQOrder);
        assertEquals(4, saved.modelNo);
        assertEquals(8, saved.instructionSet);
    }

    @Test public void hamlibPreservesTypedKeysAndUnrelatedPreferences() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "test_hamlib_settings";
        android.content.SharedPreferences prefs = context.getSharedPreferences(file, 0);
        android.content.SharedPreferences modes = context.getSharedPreferences(file + "_modes", 0);
        try {
            prefs.edit().clear().putInt("model_id", 42).putString("other", "keep").apply();
            SettingsRepository.Store noSql = (k, v, s) -> fail("unexpected config write " + k);
            modes.edit().clear().putString("mgm", "USB").putInt("digibrig_rx_hz", 48000).apply();
            SettingsRepository repo = new SettingsRepository(noSql, prefs, modes);
            assertEquals("USB", repo.getCurrent().modulation(false));
            assertEquals(48000, repo.getCurrent().digitalReceiveRate);
            repo.setModulation(true, "LSB");
            repo.setModulation(false, "PKTUSB");
            repo.setDigitalReceiveRate(12000);
            assertEquals("LSB", modes.getString("phone", ""));
            assertEquals("PKTUSB", modes.getString("mgm", ""));
            assertEquals(12000, modes.getInt("digibrig_rx_hz", 0));
            assertEquals(42, repo.getCurrent().hamlibModel);
            assertFalse(repo.getCurrent().g90Acc);
            repo.setHamlibModel(123);
            repo.setG90Acc(true);
            assertEquals(123, prefs.getInt("model_id", 0));
            assertTrue(prefs.getBoolean("g90_acc_compatibility", false));
            assertEquals("keep", prefs.getString("other", ""));
            assertEquals(repo.getCurrent(), new SettingsRepository(noSql, prefs, modes).getCurrent());
        } finally {
            // Wait for pending apply() writes before deleting these test files.
            assertTrue(prefs.edit().clear().commit());
            assertTrue(modes.edit().clear().commit());
            context.deleteSharedPreferences(file);
            context.deleteSharedPreferences(file + "_modes");
        }
    }
}
