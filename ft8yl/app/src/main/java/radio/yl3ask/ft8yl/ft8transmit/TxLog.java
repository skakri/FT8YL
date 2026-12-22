package radio.yl3ask.ft8yl.ft8transmit;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.AppContext;
import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;

/**
 * Every completed transmission, one tab-separated line each in the private file tx_log.txt: slot
 * start (UTC), dial Hz, tone Hz, mode, message. Dial plus tone is the frequency on air. Written on
 * its own thread, and a failure is only logged, so it can never hold up or stop a transmission.
 */
final class TxLog {
    static final String FILE_NAME = "tx_log.txt";
    static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "tx-log");
        thread.setDaemon(true);
        return thread;
    });
    /** Tests write elsewhere. */
    static volatile File directory;

    private TxLog() { }

    /** {@code utc} is when the slot worker started, {@code rfHz} the confirmed frequency on air or null. */
    static void sent(Ft8Message message, long utc, Long rfHz) {
        try {
            String line = line(message, utc, rfHz);
            WRITER.execute(() -> {
                try {
                    append(line);
                } catch (IOException | RuntimeException error) {
                    Log.w("TxLog", "Could not log a transmission", error);
                }
            });
        } catch (RuntimeException error) {
            Log.w("TxLog", "Could not log a transmission", error);
        }
    }

    static String line(Ft8Message message, long utc, Long rfHz) {
        boolean ft4 = message.transmitState.isFT4;
        long slotMs = ft4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
        // The worker wakes up to 50 ms before its slot, so take the nearest boundary.
        long slot = Math.round((double) utc / slotMs) * slotMs;
        int tone = Math.round(message.freq_hz);
        // The band is the receive dial. A split radio may transmit elsewhere; Center tone and Fake It
        // move the dial and the tone together, which leaves this pair as shown in the app.
        long dial = rfHz == null ? message.band : rfHz - tone;
        return Instant.ofEpochMilli(slot).truncatedTo(ChronoUnit.SECONDS) + "\t" + dial + "\t" + tone + "\t"
                + (ft4 ? "FT4" : "FT8") + "\t" + message.getMessageText().trim().replaceAll("\\s+", " ") + "\n";
    }

    private static void append(String line) throws IOException {
        File target = directory == null ? AppContext.getContext().getFilesDir() : directory;
        try (FileOutputStream out = new FileOutputStream(new File(target, FILE_NAME), true)) {
            out.write(line.getBytes(StandardCharsets.UTF_8));
        }
    }
}
