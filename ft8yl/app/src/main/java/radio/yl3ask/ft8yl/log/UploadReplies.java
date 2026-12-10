package radio.yl3ask.ft8yl.log;

import java.util.Locale;

/**
 * How each logbook's reply maps to an upload outcome. Kept free of Android and network code so the
 * rules (duplicates count as done, bad keys hold the queue, server errors retry) can be tested.
 */
final class UploadReplies {
    private UploadReplies() { }

    /**
     * Wavelog's POST index.php/api/qso, per its Api controller: 201 "created" on success; 400
     * "abort" with "Duplicate for" when the same call, minute, band and mode exists; 401/403 for a
     * bad key, read-only key or foreign station; other 400 "abort" when the QSO itself is invalid.
     */
    static LogUploader.Outcome wavelog(int code, String body) {
        String text = body == null ? "" : body;
        if (code / 100 == 2 && text.contains("\"created\"")) return LogUploader.Outcome.done();
        if (text.contains("Duplicate for")) return LogUploader.Outcome.done();
        if (code == 401 || code == 403) return LogUploader.Outcome.setup(reason(text, "HTTP " + code));
        if (code == 429 || code / 100 == 5) return LogUploader.Outcome.retry("HTTP " + code);
        // 400 "abort", 200 without "created" (e.g. "wrong JSON") or anything unexpected.
        return LogUploader.Outcome.rejected(reason(text, "HTTP " + code));
    }

    /**
     * QRZ Logbook ACTION=INSERT: 200 with RESULT=OK on success, RESULT=FAIL with a REASON (a
     * duplicate says "duplicate"), RESULT=AUTH for a bad key.
     */
    static LogUploader.Outcome qrz(int code, String body) {
        if (code == 429 || code / 100 == 5) return LogUploader.Outcome.retry("HTTP " + code);
        if (code / 100 != 2) return LogUploader.Outcome.setup("HTTP " + code);
        String result = field(body, "RESULT");
        String reason = field(body, "REASON");
        String lower = reason.toLowerCase(Locale.ROOT);
        if ("OK".equalsIgnoreCase(result) || "REPLACE".equalsIgnoreCase(result)) return LogUploader.Outcome.done();
        if (lower.contains("duplicate")) return LogUploader.Outcome.done();
        if ("AUTH".equalsIgnoreCase(result) || lower.contains("key"))
            return LogUploader.Outcome.setup(reason.isEmpty() ? "API key not accepted" : reason);
        return LogUploader.Outcome.rejected(reason.isEmpty() ? String.valueOf(body) : reason);
    }

    /** Same QSO as Wavelog's duplicate check: call, UTC date and minute, band, mode. */
    static String qsoKey(String call, String date, String timeOn, String band, String mode) {
        String time = timeOn == null ? "" : timeOn;
        return String.join("|",
                String.valueOf(call).trim().toUpperCase(Locale.ROOT),
                String.valueOf(date).trim(),
                time.length() >= 4 ? time.substring(0, 4) : time,
                String.valueOf(band).trim().toUpperCase(Locale.ROOT),
                String.valueOf(mode).trim().toUpperCase(Locale.ROOT));
    }

    private static String reason(String body, String fallback) {
        String text = body.replace("<br>", " ").trim();
        return text.isEmpty() ? fallback : (text.length() > 200 ? text.substring(0, 200) : text);
    }

    private static String field(String body, String name) {
        if (body == null) return "";
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equalsIgnoreCase(name)) {
                try {
                    return java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
                    return pair.substring(eq + 1);
                }
            }
        }
        return "";
    }
}
