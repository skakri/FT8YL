package radio.yl3ask.ft8yl.log;

import radio.yl3ask.ft8yl.settings.Settings;

import java.io.IOException;

/** One online logbook (Wavelog, QRZ) that UploadQueue sends QSOs to. */
interface LogUploader {
    /** Stable name, stored with queued QSOs. */
    String service();

    /** Uploading is switched on and configured. */
    boolean enabled(Settings settings);

    /** Sends one ADIF record. An IOException means "try again later". */
    Outcome upload(Settings settings, String adif) throws IOException;

    /** What a reply means for the queued QSO. */
    final class Outcome {
        enum Kind {
            /** Stored, or already there (a duplicate): done for good. */
            DONE,
            /** Temporary trouble (server error, rate limit): retry with backoff. */
            RETRY,
            /** Bad key, permissions or station: retry once the settings are fixed. */
            SETUP,
            /** The logbook refuses this QSO itself: retrying will not help. */
            REJECTED
        }

        final Kind kind;
        final String detail;

        private Outcome(Kind kind, String detail) {
            this.kind = kind;
            this.detail = detail;
        }

        static Outcome done() { return new Outcome(Kind.DONE, null); }
        static Outcome retry(String detail) { return new Outcome(Kind.RETRY, detail); }
        static Outcome setup(String detail) { return new Outcome(Kind.SETUP, detail); }
        static Outcome rejected(String detail) { return new Outcome(Kind.REJECTED, detail); }
    }
}
