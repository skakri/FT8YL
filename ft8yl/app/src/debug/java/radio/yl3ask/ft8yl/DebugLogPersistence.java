package radio.yl3ask.ft8yl;

import android.content.Context;
import android.os.Process;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Keeps a bounded, private history of this process's debug logcat messages. */
final class DebugLogPersistence {
    private static final String TAG = "DebugLogPersistence";
    private static final long FILE_LIMIT = 2L * 1024 * 1024;
    private static final int FILE_COUNT = 4;
    private static final long POLL_MILLIS = 3000;
    private static final String DECODER_TRACE_TAG = "======decode_wrapper.c====";

    private DebugLogPersistence() { }

    static void start(Context context) {
        File directory = new File(context.getNoBackupFilesDir(), "debug-logs");
        Thread thread = new Thread(() -> capture(directory), "debug-log-capture");
        thread.setDaemon(true);
        thread.start();
    }

    private static void capture(File directory) {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            Log.e(TAG, "Could not create debug log directory");
            return;
        }
        String cursor = null;
        int cursorCount = 0;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                java.lang.ProcessBuilder builder = new java.lang.ProcessBuilder(
                        "logcat", "-d", "-v", "epoch", "-v", "usec", "--pid=" + Process.myPid(),
                        "-T", cursor == null ? "1" : cursor,
                        // The prebuilt decoder traces every decode at error level (~30k lines/hour),
                        // which would rotate everything else out of the bounded history.
                        DECODER_TRACE_TAG + ":S", "*:V");
                builder.redirectErrorStream(true);
                java.lang.Process logcat = builder.start();
                int seenAtCursor = 0;
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        logcat.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder batch = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String trimmed = line.trim();
                        int end = trimmed.indexOf(' ');
                        if (end < 0 || !Character.isDigit(trimmed.charAt(0))) continue;
                        String timestamp = trimmed.substring(0, end);
                        if (cursor != null && timestamp.compareTo(cursor) < 0) continue;
                        if (timestamp.equals(cursor)) {
                            if (++seenAtCursor <= cursorCount) continue;
                            cursorCount++;
                        } else {
                            cursor = timestamp;
                            cursorCount = 1;
                            seenAtCursor = 1;
                        }
                        batch.append(line).append('\n');
                        if (batch.length() >= 16384) {
                            append(directory, batch.toString());
                            batch.setLength(0);
                        }
                    }
                    if (batch.length() != 0) append(directory, batch.toString());
                } finally {
                    logcat.destroy();
                }
                Thread.sleep(POLL_MILLIS);
            } catch (IOException error) {
                Log.e(TAG, "Debug log capture failed", error);
                try { Thread.sleep(POLL_MILLIS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void append(File directory, String line) throws IOException {
        File current = new File(directory, "logcat.0.txt");
        byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        if (current.length() + bytes.length > FILE_LIMIT) {
            for (int i = FILE_COUNT - 1; i > 0; i--) {
                File previous = new File(directory, "logcat." + (i - 1) + ".txt");
                File next = new File(directory, "logcat." + i + ".txt");
                if (next.exists() && !next.delete()) throw new IOException("Cannot remove old log");
                if (previous.exists() && !previous.renameTo(next)) {
                    throw new IOException("Cannot rotate debug log");
                }
            }
        }
        try (FileOutputStream stream = new FileOutputStream(current, true)) {
            stream.write(bytes);
        }
    }
}
