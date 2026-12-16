package radio.yl3ask.ft8yl.log;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.SseServer;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import static org.junit.Assert.*;

public class PskSpotterTest {
    private final String station = preferences().myCallsign;
    private final String antenna = preferences().antenna;
    private final String rig = preferences().rigName;
    private final SseServer sse = GeneralVariables.sseServer;
    private final BlockingQueue<byte[]> packets = new LinkedBlockingQueue<>();

    @Before public void setup() {
        settings().load("callsign", "N0CALL");
        settings().load("antenna", "");
        settings().load("rigName", "IC-705");
        GeneralVariables.sseServer = null;
    }

    @After public void restore() {
        settings().load("callsign", station);
        settings().load("antenna", antenna);
        settings().load("rigName", rig);
        GeneralVariables.sseServer = sse;
    }

    private static Ft8Message row(String call, int snr) {
        Ft8Message message = new Ft8Message("CQ", call, "FN31") {
            @Override public String getMaidenheadGrid(DatabaseOpr db) { return "FN31"; }
        };
        message.band = 14074000;
        message.freq_hz = 1234;
        message.snr = snr;
        return message;
    }

    private byte[] next() throws Exception {
        byte[] bytes = packets.poll(5, TimeUnit.SECONDS);
        assertNotNull(bytes);
        assertEquals(bytes.length, ByteBuffer.wrap(bytes).getShort(2));
        return bytes;
    }

    private static String fields(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    @Test public void metadataFailureAndInvalidSpotsDoNotLoseNeighbors() throws Exception {
        try (PskSpotter spotter = new PskSpotter(packets::add)) {
            spotter.setEnabled(true);
            settings().load("antenna", new String(new char[256]));
            spotter.report(Arrays.asList(row("BAD", 0)), false, null);
            settings().load("antenna", "Dipole");
            spotter.report(Arrays.asList(row("N0CALL", 0)), false, null);
            spotter.report(Arrays.asList(row("K1ABC", -12), row("BAD", 128), row("N0CALL/P", 0),
                    row("K2ABC", 10)), true, null);
            String first = fields(next());
            assertTrue(first.contains("K1ABC") && first.contains("K2ABC"));
            assertFalse(first.contains("BAD") || first.contains("N0CALL/P"));
            assertTrue(first.contains("FT4") && first.contains("Dipole") && first.contains("IC-705"));
            settings().load("rigName", "IC-7300");
            spotter.report(Arrays.asList(row("K3ABC", 7)), false, null);
            String second = fields(next());
            assertTrue(second.contains("FT8") && second.contains("IC-7300"));
            assertFalse(second.contains("IC-705"));
        }
    }

    @Test public void disablingDropsOldQueueAndPreventsOverlappingSenders() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger(), max = new AtomicInteger();
        try (PskSpotter spotter = new PskSpotter(bytes -> {
            max.accumulateAndGet(active.incrementAndGet(), Math::max);
            packets.add(bytes);
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } finally {
                active.decrementAndGet();
            }
        })) {
            spotter.setEnabled(true);
            spotter.report(Arrays.asList(row("K1ABC", 1)), false, null);
            assertTrue(fields(next()).contains("K1ABC"));
            for (int i = 0; i < 3; i++) {
                spotter.setEnabled(false);
                spotter.report(Arrays.asList(row("OFF", 2)), false, null);
                spotter.setEnabled(true);
                spotter.report(Arrays.asList(row("K2ABC" + i, 3)), true, null);
            }
            release.countDown();
            assertTrue(fields(next()).contains("K2ABC2"));
            assertEquals(1, max.get());
        }
    }

    @Test public void failedDeliveryRetriesTheSamePacket() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        try (PskSpotter spotter = new PskSpotter(bytes -> {
            packets.add(bytes);
            if (attempts.incrementAndGet() == 1) throw new IOException("offline");
        })) {
            spotter.setEnabled(true);
            spotter.report(Arrays.asList(row("K1ABC", -12)), false, null);
            assertArrayEquals(next(), next());
        }
    }

    @Test public void disableCancelsRetryAndDiscardsPartialBatch() throws Exception {
        try (PskSpotter spotter = new PskSpotter(bytes -> {
            packets.add(bytes);
            if (fields(bytes).contains("K1ABC")) throw new IOException("offline");
        })) {
            spotter.setEnabled(true);
            spotter.report(Arrays.asList(row("K1ABC", 1)), false, null);
            assertTrue(fields(next()).contains("K1ABC"));
            spotter.report(Arrays.asList(row("K2ABC", 2)), false, null);
            spotter.setEnabled(false);
            spotter.setEnabled(true);
            spotter.report(Arrays.asList(row("K3ABC", 3)), false, null);
            String current = fields(next());
            assertTrue(current.contains("K3ABC"));
            assertFalse(current.contains("K2ABC"));
            assertNull(packets.poll(2500, TimeUnit.MILLISECONDS));
        }
    }

    @Test public void packetRolloverKeepsEachValidRowOnce() throws Exception {
        try (PskSpotter spotter = new PskSpotter(packets::add)) {
            spotter.setEnabled(true);
            ArrayList<Ft8Message> rows = new ArrayList<>();
            for (int i = 100; i < 160; i++) rows.add(row("K" + i + "AB", -1));
            spotter.report(rows, true, null);
            StringBuilder received = new StringBuilder();
            int sequence = 1;
            do {
                byte[] data = next();
                assertEquals(sequence++, ByteBuffer.wrap(data).getInt(8));
                assertTrue(data.length <= 512);
                assertEquals(0, data.length % 4);
                received.append(fields(data));
            } while (received.indexOf("K159AB") < 0);
            for (Ft8Message row : rows) {
                String call = row.getCallsignFrom();
                assertTrue(received.indexOf(call) >= 0);
                assertEquals(received.indexOf(call), received.lastIndexOf(call));
            }
        }
    }

    @Test public void originalFt8WireFormatWithAndWithoutAntenna() {
        // Captured offline from e624d10. Mask only export time and random observation ID.
        String[] fixtures = {
            "AAoAvAAAAAAAAAABAAAAAAADACSZkgADAAGAAv//AAB2j4AE//8AAHaPgAj//wAAdo8AAAACAESZkwAIgAH//wAAdo+ABQAEAAB2j4AGAAEAAHaPgAcAAQAAdo+ACv//AAB2j4ALAAEAAHaPgAP//wAAdo8AlgAEmZIAJAZOMENBTEwGQUEwMGFhEUZUOFlMIHRlc3QgSUMtNzA1mZMAIAVLMUFCQwDWxWL0AANGVDgBBEZOMzFlU/EAAAA=",
            "AAoAzAAAAAAAAAABAAAAAAADACyZkgAEAAGAAv//AAB2j4AE//8AAHaPgAj//wAAdo+ACf//AAB2jwAAAAIARJmTAAiAAf//AAB2j4AFAAQAAHaPgAYAAQAAdo+ABwABAAB2j4AK//8AAHaPgAsAAQAAdo+AA///AAB2jwCWAASZkgAsBk4wQ0FMTAZBQTAwYWERRlQ4WUwgdGVzdCBJQy03MDUGRGlwb2xlAJmTACAFSzFBQkMA1sVi9AADRlQ4AQRGTjMxZVPxAAAA"
        };
        for (int i = 0; i < fixtures.length; i++) {
            PSKReporter packet = new PSKReporter("N0CALL", "AA00aa", i == 0 ? "" : "Dipole", "FT8YL test IC-705");
            assertTrue(packet.append("K1ABC", -12, 14075234, 1700000000L, "FT8", "FN31"));
            byte[] data = packet.finish();
            Arrays.fill(data, 4, 8, (byte) 0);
            Arrays.fill(data, 12, 16, (byte) 0);
            assertArrayEquals(Base64.getDecoder().decode(fixtures[i]), data);
        }
    }
}
