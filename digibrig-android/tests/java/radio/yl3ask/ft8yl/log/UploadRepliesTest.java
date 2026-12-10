package radio.yl3ask.ft8yl.log;

/** Checks how logbook replies decide whether a queued QSO is done, retried, held or refused. */
public class UploadRepliesTest {
    public static void main(String[] args) {
        // Wavelog, per its Api controller.
        expect(UploadReplies.wavelog(201, "{\"status\":\"created\",\"adif_count\":1}"), LogUploader.Outcome.Kind.DONE, "created");
        expect(UploadReplies.wavelog(400, "{\"status\":\"abort\",\"messages\":[\"\",\"Date/Time: 2026-12-10 14:03:00 Callsign: DL1ABC Band: 20m Duplicate for YL3ASK<br>\"]}"),
                LogUploader.Outcome.Kind.DONE, "duplicate counts as uploaded");
        expect(UploadReplies.wavelog(401, "{\"status\":\"failed\",\"reason\":\"missing or wrong api key\"}"), LogUploader.Outcome.Kind.SETUP, "bad key");
        expect(UploadReplies.wavelog(403, "{\"status\":\"failed\",\"reason\":\"API key does not have write permissions\"}"), LogUploader.Outcome.Kind.SETUP, "read-only key");
        expect(UploadReplies.wavelog(502, ""), LogUploader.Outcome.Kind.RETRY, "server error");
        expect(UploadReplies.wavelog(429, ""), LogUploader.Outcome.Kind.RETRY, "rate limit");
        expect(UploadReplies.wavelog(400, "{\"status\":\"abort\",\"messages\":[\"Missing or invalid CALL\"]}"), LogUploader.Outcome.Kind.REJECTED, "invalid QSO");
        expect(UploadReplies.wavelog(200, "{\"status\":\"failed\",\"reason\":\"wrong JSON\"}"), LogUploader.Outcome.Kind.REJECTED, "wrong JSON");

        // QRZ Logbook.
        expect(UploadReplies.qrz(200, "RESULT=OK&LOGID=123&COUNT=1"), LogUploader.Outcome.Kind.DONE, "QRZ ok");
        expect(UploadReplies.qrz(200, "RESULT=FAIL&REASON=Unable to add QSO to database: duplicate&EXTENDED="), LogUploader.Outcome.Kind.DONE, "QRZ duplicate");
        expect(UploadReplies.qrz(200, "RESULT=AUTH&REASON=invalid api key"), LogUploader.Outcome.Kind.SETUP, "QRZ bad key");
        expect(UploadReplies.qrz(503, ""), LogUploader.Outcome.Kind.RETRY, "QRZ down");
        expect(UploadReplies.qrz(200, "RESULT=FAIL&REASON=wrong station_callsign"), LogUploader.Outcome.Kind.REJECTED, "QRZ refuses QSO");

        // The queue key matches Wavelog's duplicate check: call, date, minute, band, mode.
        check(UploadReplies.qsoKey("dl1abc", "20261210", "140312", "20m", "ft8")
                .equals(UploadReplies.qsoKey("DL1ABC", "20261210", "140359", "20M", "FT8")), "same minute is the same QSO");
        check(!UploadReplies.qsoKey("DL1ABC", "20261210", "140312", "20m", "FT8")
                .equals(UploadReplies.qsoKey("DL1ABC", "20261210", "140412", "20m", "FT8")), "next minute is a new QSO");
        System.out.println("upload reply rules passed");
    }

    private static void expect(LogUploader.Outcome outcome, LogUploader.Outcome.Kind kind, String what) {
        check(outcome.kind == kind, what + ": expected " + kind + ", got " + outcome.kind + " (" + outcome.detail + ")");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
