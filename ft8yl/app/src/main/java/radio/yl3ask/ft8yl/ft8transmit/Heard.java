package radio.yl3ask.ft8yl.ft8transmit;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;

/** What one decoded message says about its sender. */
public final class Heard {
    enum Kind {
        /** Addressed to us. */
        US,
        CQ,
        /** RR73 or 73 to someone else: that contact is ending. */
        ENDING,
        /** Partway through a contact with someone else. */
        OTHER,
        /** Heard, but to whom or what is unclear: a hashed address could still be us. */
        UNCLEAR
    }

    final String from, partner, text;
    final Kind kind;
    /** 1 grid, 2 report, 3 R-report, 4 RR73 or RRR, 5 73; meaningful for messages to us. */
    final int step;
    final int snr, sequence;
    final float frequency;

    Heard(String from, String partner, Kind kind, int step, String text, int snr, float frequency, int sequence) {
        this.from = from;
        this.partner = partner;
        this.kind = kind;
        this.step = step;
        this.text = text;
        this.snr = snr;
        this.frequency = frequency;
        this.sequence = sequence;
    }

    /** Null when nobody we could work is named as the sender. */
    static Heard of(Ft8Message msg, String me) {
        String from = msg.getCallsignFrom();
        if (from == null || from.trim().isEmpty() || from.contains("...") || GeneralVariables.checkIsMyCallsign(from, me)
                || (msg.i3 == 0 && (msg.n3 == 0 || msg.n3 == 5))) return null;
        String to = msg.getCallsignTo();
        int step = GeneralVariables.checkFunOrder(msg);
        Kind kind;
        if (msg.checkIsCQ()) kind = Kind.CQ;
        else if (to == null || to.trim().isEmpty() || to.contains("...") || step < 1 || step > 5) kind = Kind.UNCLEAR;
        else if (GeneralVariables.checkIsMyCallsign(to, me)) kind = Kind.US;
        else kind = isFinal(msg.extraInfo) ? Kind.ENDING : Kind.OTHER;
        return new Heard(from.trim(), to, kind, step, msg.extraInfo, msg.snr, msg.freq_hz, msg.getSequence());
    }

    /** RR73 and 73 end a contact for their sender; a plain RRR still waits for a 73. */
    public static boolean isFinal(String text) {
        return text != null && (text.trim().equalsIgnoreCase("RR73") || text.trim().equals("73"));
    }

    /** The signal report in a message, with or without its R; null if it has none. */
    static Integer report(String text) {
        if (text == null) return null;
        String value = text.trim();
        if (value.startsWith("R")) value = value.substring(1).trim();
        return value.matches("[+-][0-9]{2}") ? Integer.valueOf(value) : null;
    }
}
