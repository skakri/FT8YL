package radio.yl3ask.ft8yl.log;

import radio.yl3ask.ft8yl.html.ImportTaskList;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;

/**
 * Log file import (streaming).
 * Reads with a BufferedReader chunk by chunk; on each <eor> it parses one record and returns it via callback,
 * so memory use is O(record size) instead of O(file size), avoiding OOM on large files.
 *
 * @author BGY70Z
 * @date 2023-03-20
 * @author BV6LC
 * @date 2025-02 switched to streaming to fix OOM on large imports
 */

public class LogFileImport {
    private static final String TAG = "LogFileImport";
    private final String logFileName;
    private final HashMap<Integer,String> errorLines = new HashMap<>();
    private ImportTaskList.ImportTask importTask;

    /** Callback for each record */
    public interface RecordCallback {
        void onRecord(HashMap<String, String> record, int index);
    }

    public LogFileImport(ImportTaskList.ImportTask task, String logFileName) {
        importTask = task;
        this.logFileName = logFileName;
    }

    /**
     * Stream all records. Reads the file chunk by chunk; on each &lt;eor&gt; it parses one record and calls back,
     * without loading the whole file into memory.
     *
     * @param callback called after each record is parsed
     * @return total number of records
     * @throws IOException on read errors
     */
    public int processRecords(RecordCallback callback) throws IOException {
        int count = 0;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(logFileName)), 8192)) {

            StringBuilder buf = new StringBuilder();
            boolean pastHeader = false;
            char[] readBuf = new char[4096];
            int charsRead;

            while ((charsRead = reader.read(readBuf)) != -1) {
                buf.append(readBuf, 0, charsRead);

                // header not skipped yet, look for <eoh>
                if (!pastHeader) {
                    int eohIdx = indexOfIgnoreCase(buf, "<eoh>");
                    if (eohIdx >= 0) {
                        pastHeader = true;
                        buf.delete(0, eohIdx + 5); // remove the header
                    } else {
                        // keep the last 5 characters (in case <eoh> is split across chunks)
                        if (buf.length() > 4096) {
                            buf.delete(0, buf.length() - 5);
                        }
                        continue;
                    }
                }

                // process records ending with <eor> one by one
                count = processBuffer(buf, callback, count);
            }

            // process any leftover record (one without a trailing <eor>)
            if (pastHeader && buf.length() > 0 && buf.toString().contains("<")) {
                count++;
                try {
                    HashMap<String, String> record = parseOneRecord(buf.toString());
                    if (!record.isEmpty()) {
                        callback.onRecord(record, count);
                    }
                } catch (Exception e) {
                    errorLines.put(count, buf.toString().replace("<", "&lt;"));
                    importTask.readErrorCount = errorLines.size();
                }
            }
        }

        return count;
    }

    /**
     * Take all complete records (separated by &lt;eor&gt;) from buf, parse each and call back.
     * Processed data is removed from buf; any incomplete remainder stays for the next chunk.
     */
    private int processBuffer(StringBuilder buf, RecordCallback callback, int count) {
        while (true) {
            int eorIdx = indexOfIgnoreCase(buf, "<eor>");
            if (eorIdx < 0) break;

            String recordStr = buf.substring(0, eorIdx);
            buf.delete(0, eorIdx + 5);

            count++;
            if (!recordStr.contains("<")) continue;

            try {
                HashMap<String, String> record = parseOneRecord(recordStr);
                callback.onRecord(record, count);
            } catch (Exception e) {
                errorLines.put(count, recordStr.replace("<", "&lt;"));
                importTask.readErrorCount = errorLines.size();
            }
        }
        return count;
    }

    /**
     * Parse one ADIF record string into a HashMap.
     * Same parsing logic as the original getLogRecords().
     */
    private HashMap<String, String> parseOneRecord(String recordStr) {
        HashMap<String, String> record = new HashMap<>();
        String[] fields = recordStr.split("<");

        for (String field : fields) {
            if (field.length() <= 1) continue;

            String[] values = field.split(">");
            if (values.length <= 1) continue;

            if (values[0].contains(":")) {
                String[] ttt = values[0].split(":");
                if (ttt.length > 1) {
                    String name = ttt[0];
                    int valueLen = Integer.parseInt(ttt[1]);
                    if (valueLen > 0) {
                        if (values[1].length() < valueLen) {
                            valueLen = values[1].length() - 1;
                        }
                        String value = values[1].substring(0, valueLen);
                        record.put(name.toUpperCase(), value);
                    }
                }
            }
        }
        return record;
    }

    /**
     * Case-insensitive substring search in a StringBuilder; returns the start index.
     * Creates no new String objects, avoiding extra allocation.
     */
    private static int indexOfIgnoreCase(StringBuilder sb, String target) {
        int targetLen = target.length();
        int limit = sb.length() - targetLen;
        for (int i = 0; i <= limit; i++) {
            boolean match = true;
            for (int j = 0; j < targetLen; j++) {
                if (Character.toLowerCase(sb.charAt(i + j))
                        != Character.toLowerCase(target.charAt(j))) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
        }
        return -1;
    }

    /**
     * Quick pre-scan that only counts &lt;eor&gt; to get the total number of records.
     * No parsing, very low memory use, fast.
     * Used to set the progress bar total before processRecords().
     */
    public int countRecords() throws IOException {
        int count = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(logFileName)), 8192)) {

            StringBuilder buf = new StringBuilder();
            boolean pastHeader = false;
            char[] readBuf = new char[8192];
            int charsRead;

            while ((charsRead = reader.read(readBuf)) != -1) {
                buf.append(readBuf, 0, charsRead);

                if (!pastHeader) {
                    int eohIdx = indexOfIgnoreCase(buf, "<eoh>");
                    if (eohIdx >= 0) {
                        pastHeader = true;
                        buf.delete(0, eohIdx + 5);
                    } else {
                        if (buf.length() > 8192) {
                            buf.delete(0, buf.length() - 5);
                        }
                        continue;
                    }
                }

                // only count <eor>, don't parse content
                while (true) {
                    int eorIdx = indexOfIgnoreCase(buf, "<eor>");
                    if (eorIdx < 0) break;
                    count++;
                    buf.delete(0, eorIdx + 5);
                }

                // keep the tail in case of a split across chunks
                if (buf.length() > 5) {
                    String tail = buf.substring(buf.length() - 5);
                    buf.setLength(0);
                    buf.append(tail);
                }
            }
        }
        return count;
    }

    public int getErrorCount() {
        return errorLines.size();
    }

    public HashMap<Integer, String> getErrorLines() {
        return errorLines;
    }
}
