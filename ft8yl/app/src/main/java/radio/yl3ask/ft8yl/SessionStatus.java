package radio.yl3ask.ft8yl;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What the session notification says: a title, three short values, and one line of text for Android
 * versions that cannot show the values. Two equal statuses look the same, so only a change is posted;
 * the system moves the timers by itself.
 */
public final class SessionStatus {
    /** NONE: no radio link to lose, such as audio from the microphone. */
    enum Link { NONE, CONNECTING, UP, LOST }

    /** Why the app turned TX off. NONE while TX is on, and when the operator turned it off. */
    public enum Stop { NONE, DONE, ABANDONED, TIME, LOCKED, ERROR, LINK }

    enum Tone { PLAIN, GOOD, CAUTION, ON_AIR }

    static final class Input {
        /** NONE only once the session has started. */
        Link link = Link.CONNECTING;
        boolean receiving, txEnabled, onAir, reconnecting, freeText, finishing, listening;
        String frequency;
        /** The station being worked; null for CQ. */
        String station;
        /** The message being sent, 1 to 6, and which try this is; attempts 0 means no limit. */
        int step, attempt, attempts;
        /** How many callers wait for the operator to pick one; {@link #caller} is the first. */
        int choosing;
        int heard;
        /** Who called us in the last seconds, or null. */
        String caller;
        Stop stop = Stop.NONE;
        /** On the elapsed clock: when the watchdog ends TX, and when the link was lost. */
        long deadline, lostAt;
    }

    /** A short text, or a timer to or from a moment on the elapsed clock when text is null. */
    static final class Value {
        final String label, text;
        final Tone tone;
        final long at;
        final boolean countsUp;

        private Value(String label, String text, Tone tone, long at, boolean countsUp) {
            this.label = label;
            this.text = text;
            this.tone = tone;
            this.at = at;
            this.countsUp = countsUp;
        }

        @Override public String toString() { return label + ' ' + text + ' ' + tone + ' ' + at + ' ' + countsUp; }
    }

    final String title, text, chip;
    final boolean canStop, onAir;
    /** When TX ends, on the elapsed clock; 0 with TX off. */
    final long deadline;
    final List<Value> values = new ArrayList<>();

    private SessionStatus(Input in, String title, String text, String chip) {
        this.title = title;
        this.text = text;
        this.chip = chip;
        canStop = in.txEnabled;
        onAir = in.onAir;
        deadline = in.txEnabled ? in.deadline : 0;
    }

    private SessionStatus show(String label, String text, Tone tone) {
        values.add(new Value(label, text, tone, 0, false));
        return this;
    }

    private SessionStatus time(String label, long at, boolean countsUp) {
        values.add(new Value(label, null, Tone.PLAIN, at, countsUp));
        return this;
    }

    private static String count(int number) { return number > 9999 ? "9999+" : String.valueOf(number); }

    static SessionStatus of(Input in) {
        Tone off = in.stop == Stop.NONE || in.stop == Stop.DONE || in.stop == Stop.ABANDONED ? Tone.PLAIN : Tone.CAUTION;
        if (in.link == Link.LOST)
            return new SessionStatus(in, "Radio disconnected",
                    (in.txEnabled ? "TX is on, " : "TX is off, ") + (in.reconnecting ? "reconnecting" : "open to reconnect"),
                    in.txEnabled ? "No link" : "TX off")
                    .show("Link", "Lost", Tone.CAUTION).show("TX", in.txEnabled ? "On" : "Off", off)
                    .time("For", in.lostAt, true);
        if (in.txEnabled) return transmitting(in);
        SessionStatus status;
        String now = in.onAir ? "TX" : "RX";
        if (in.link == Link.CONNECTING) {
            status = new SessionStatus(in, "Connecting to radio", "TX is off", null);
            now = "Wait";
        } else if (in.caller != null) {
            status = new SessionStatus(in, in.caller + " is calling you", "TX is off, open to answer", in.caller);
        } else if (in.stop != Stop.NONE) {
            status = new SessionStatus(in, in.stop == Stop.DONE ? "Contact finished"
                    : in.stop == Stop.ABANDONED ? "Contact abandoned" : "TX stopped, " + reason(in.stop),
                    "Open to turn TX on", "TX off");
        } else if (!in.receiving) {
            status = new SessionStatus(in, "Receive paused", "TX is off", null);
            now = "Paused";
        } else {
            status = new SessionStatus(in, "Listening on " + in.frequency, "TX is off", "RX");
        }
        return status.show("Now", now, in.onAir ? Tone.ON_AIR : now.equals("RX") ? Tone.GOOD : Tone.PLAIN)
                .show("TX", "Off", off).show("Heard", count(in.heard), Tone.PLAIN);
    }

    private static SessionStatus transmitting(Input in) {
        String now = in.onAir ? "On air" : "Listening";
        if (in.finishing && !in.onAir && in.station != null)
            return new SessionStatus(in, "Finished with " + in.station, "Listening in case it asks again", in.station)
                    .show("Now", "RX", Tone.GOOD).show("Heard", count(in.heard), Tone.PLAIN)
                    .time("TX stops", in.deadline, false);
        if (in.choosing > 0 && !in.onAir && !in.freeText)
            return new SessionStatus(in, in.choosing == 1 ? in.caller + " is calling you" : in.choosing + " stations are calling you",
                    in.choosing == 1 ? "Open to answer" : "Choose who to answer", in.choosing == 1 ? in.caller : in.choosing + " calling")
                    .show("Now", "RX", Tone.GOOD).show("Callers", count(in.choosing), Tone.CAUTION)
                    .time("TX stops", in.deadline, false);
        if (in.listening && !in.onAir && !in.freeText)
            return new SessionStatus(in, "Waiting for a CQ", "Hunt is listening", "Hunt")
                    .show("Now", "RX", Tone.GOOD).show("Heard", count(in.heard), Tone.PLAIN)
                    .time("TX stops", in.deadline, false);
        boolean cq = in.station == null;
        String tries = in.attempts > 0 ? in.attempt + " of " + in.attempts : String.valueOf(in.attempt);
        SessionStatus status = cq
                ? new SessionStatus(in, in.freeText ? "Sending free text" : "Calling CQ",
                        in.onAir ? now : "Listening for answers", in.freeText ? "TX on" : "CQ")
                : new SessionStatus(in, action(in.step) + in.station, now + ", try " + tries, in.station);
        status.show("Now", in.onAir ? "TX" : "RX", in.onAir ? Tone.ON_AIR : Tone.GOOD);
        if (cq) status.show("Heard", count(in.heard), Tone.PLAIN);
        else status.show("Try", in.attempts > 0 ? in.attempt + "/" + in.attempts : count(in.attempt), Tone.PLAIN);
        return status.time("TX stops", in.deadline, false);
    }

    private static String action(int step) {
        switch (step) {
            case 2: case 3: return "Sending report to ";
            case 4: return "Confirming with ";
            case 5: return "Sending 73 to ";
            default: return "Calling ";
        }
    }

    private static String reason(Stop stop) {
        switch (stop) {
            case TIME: return "time ran out";
            case LOCKED: return "phone was locked";
            case LINK: return "link was lost";
            default: return "radio error";
        }
    }

    /** Title and text of the alert for TX that stopped by itself; null when it needs none. */
    static String[] alert(Stop stop, String detail, boolean reconnecting) {
        switch (stop) {
            case TIME: return new String[]{"TX stopped", "Time ran out, open to turn TX on"};
            case ERROR: return new String[]{"TX stopped", detail == null ? "Open to turn TX on" : detail};
            case LINK: return new String[]{"Radio disconnected, TX is off",
                    reconnecting ? "Reconnecting, TX stays off" : "Open to reconnect"};
            default: return null; // a locked phone stops TX every time: the notification says so, quietly
        }
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof SessionStatus)) return false;
        SessionStatus that = (SessionStatus) other;
        return canStop == that.canStop && onAir == that.onAir && deadline == that.deadline
                && title.equals(that.title) && text.equals(that.text) && Objects.equals(chip, that.chip)
                && values.toString().equals(that.values.toString());
    }

    @Override public int hashCode() { return Objects.hash(title, text, deadline); }
}
