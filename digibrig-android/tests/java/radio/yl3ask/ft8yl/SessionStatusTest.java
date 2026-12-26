package radio.yl3ask.ft8yl;

import java.util.StringJoiner;
import radio.yl3ask.ft8yl.SessionStatus.Input;
import radio.yl3ask.ft8yl.SessionStatus.Link;
import radio.yl3ask.ft8yl.SessionStatus.Stop;
import radio.yl3ask.ft8yl.SessionStatus.Value;

/** What the session notification says in each operating state. */
public final class SessionStatusTest {
    private static Input listening() {
        Input in = new Input();
        in.link = Link.UP;
        in.receiving = true;
        in.frequency = "7.074 MHz";
        in.heard = 26;
        return in;
    }

    private static Input calling(String station, int step) {
        Input in = listening();
        in.txEnabled = true;
        in.station = station;
        in.step = step;
        in.attempt = 2;
        in.attempts = 4;
        in.deadline = 521_000;
        return in;
    }

    /** Title | label value, label value, label value | plain text | chip */
    private static void expect(Input in, String expected) {
        SessionStatus status = SessionStatus.of(in);
        StringJoiner values = new StringJoiner(", ");
        for (Value value : status.values) {
            values.add(value.label + " " + (value.text != null ? value.text : (value.countsUp ? "+" : "-") + value.at));
            check(value.text == null || value.text.length() <= 6, "too long to show whole: " + value.text);
            check(value.label.length() <= 10, "label too long: " + value.label);
        }
        check(status.values.size() == 3, status.values.size() + " values: " + status.title);
        String actual = status.title + " | " + values + " | " + status.text + " | " + status.chip;
        check(actual.equals(expected), "expected " + expected + "\n     got " + actual);
        check(status.canStop == in.txEnabled, "Stop TX is offered exactly while TX is on: " + status.title);
    }

    public static void main(String[] args) {
        Input in = new Input();
        expect(in, "Connecting to radio | Now Wait, TX Off, Heard 0 | TX is off | null");
        in = listening();
        in.link = Link.CONNECTING;
        in.heard = 0;
        expect(in, "Connecting to radio | Now Wait, TX Off, Heard 0 | TX is off | null");

        expect(listening(), "Listening on 7.074 MHz | Now RX, TX Off, Heard 26 | TX is off | RX");
        in = listening();
        in.link = Link.NONE; // microphone or cable audio without a radio link
        expect(in, "Listening on 7.074 MHz | Now RX, TX Off, Heard 26 | TX is off | RX");
        in = listening();
        in.receiving = false;
        expect(in, "Receive paused | Now Paused, TX Off, Heard 26 | TX is off | null");

        expect(calling(null, 6), "Calling CQ | Now RX, Heard 26, TX stops -521000 | Listening for answers | CQ");
        in = calling(null, 6);
        in.onAir = true;
        expect(in, "Calling CQ | Now TX, Heard 26, TX stops -521000 | On air | CQ");
        check(SessionStatus.of(in).onAir, "the icon follows the transmitter");

        in = calling(null, 6);
        in.freeText = true;
        expect(in, "Sending free text | Now RX, Heard 26, TX stops -521000 | Listening for answers | TX on");

        expect(calling("SV2SIH", 1), "Calling SV2SIH | Now RX, Try 2/4, TX stops -521000 | Listening, try 2 of 4 | SV2SIH");
        in = calling("SV2SIH", 1);
        in.onAir = true;
        expect(in, "Calling SV2SIH | Now TX, Try 2/4, TX stops -521000 | On air, try 2 of 4 | SV2SIH");
        in.attempts = 0; // no limit
        in.attempt = 12;
        expect(in, "Calling SV2SIH | Now TX, Try 12, TX stops -521000 | On air, try 12 | SV2SIH");
        String rest = " | Now RX, Try 2/4, TX stops -521000 | Listening, try 2 of 4 | SV2SIH";
        expect(calling("SV2SIH", 2), "Sending report to SV2SIH" + rest);
        expect(calling("SV2SIH", 3), "Sending report to SV2SIH" + rest);
        expect(calling("SV2SIH", 4), "Confirming with SV2SIH" + rest);
        expect(calling("SV2SIH", 5), "Sending 73 to SV2SIH" + rest);

        in = listening();
        in.caller = "R9SAP";
        expect(in, "R9SAP is calling you | Now RX, TX Off, Heard 26 | TX is off, open to answer | R9SAP");
        in = calling("SV2SIH", 1);
        in.caller = "R9SAP"; // the app answers by itself: the contact stays on show
        expect(in, "Calling SV2SIH" + rest);

        String off = " | Now RX, TX Off, Heard 26 | Open to turn TX on | TX off";
        in = calling(null, 6);
        in.choosing = 1;
        in.caller = "R9SAP";
        expect(in, "R9SAP is calling you | Now RX, Callers 1, TX stops -521000 | Open to answer | R9SAP");
        in.choosing = 3;
        expect(in, "3 stations are calling you | Now RX, Callers 3, TX stops -521000 | Choose who to answer | 3 calling");
        in = calling(null, 6);
        in.listening = true;
        expect(in, "Waiting for a CQ | Now RX, Heard 26, TX stops -521000 | Hunt is listening | Hunt");
        in = calling("R9SAP", 5);
        in.finishing = true;
        expect(in, "Finished with R9SAP | Now RX, Heard 26, TX stops -521000 | Listening in case it asks again | R9SAP");
        in = listening();
        in.stop = Stop.TIME;
        expect(in, "TX stopped, time ran out" + off);
        in.stop = Stop.LOCKED;
        expect(in, "TX stopped, phone was locked" + off);
        in.stop = Stop.ERROR;
        expect(in, "TX stopped, radio error" + off);
        in.stop = Stop.DONE;
        expect(in, "Contact finished" + off);
        in.stop = Stop.ABANDONED;
        expect(in, "Contact abandoned" + off);
        in.stop = Stop.LINK; // the link is back
        expect(in, "TX stopped, link was lost" + off);

        in.link = Link.LOST;
        in.lostAt = 9_000;
        in.reconnecting = true;
        expect(in, "Radio disconnected | Link Lost, TX Off, For +9000 | TX is off, reconnecting | TX off");
        in.reconnecting = false;
        expect(in, "Radio disconnected | Link Lost, TX Off, For +9000 | TX is off, open to reconnect | TX off");

        in = calling("SV2SIH", 1); // enabled again before the link is back
        in.link = Link.LOST;
        in.lostAt = 9_000;
        in.reconnecting = true;
        expect(in, "Radio disconnected | Link Lost, TX On, For +9000 | TX is on, reconnecting | No link");

        in = listening();
        in.heard = 1234567;
        check(SessionStatus.of(in).values.get(2).text.length() <= 6, "a big count is cut");

        check(SessionStatus.of(listening()).equals(SessionStatus.of(listening())), "the same state posts twice");
        Input later = calling("SV2SIH", 1), first = calling("SV2SIH", 1);
        later.deadline++;
        check(!SessionStatus.of(first).equals(SessionStatus.of(later)), "a moved deadline is not posted");

        alerts();
        System.out.println("Session status tests passed");
    }

    private static void alert(Stop stop, String expected) {
        String[] alert = SessionStatus.alert(stop, "PTT refused", true);
        String actual = alert == null ? null : alert[0] + " | " + alert[1];
        check(java.util.Objects.equals(actual, expected), stop + ": " + actual);
    }

    private static void alerts() {
        alert(Stop.NONE, null);
        alert(Stop.LOCKED, null); // every lock does this
        alert(Stop.DONE, null); // and so does every contact
        alert(Stop.ABANDONED, null);
        alert(Stop.TIME, "TX stopped | Time ran out, open to turn TX on");
        alert(Stop.ERROR, "TX stopped | PTT refused");
        alert(Stop.LINK, "Radio disconnected, TX is off | Reconnecting, TX stays off");
        check(SessionStatus.alert(Stop.LINK, null, false)[1].equals("Open to reconnect"), "no reconnection promised");
        check(SessionStatus.alert(Stop.ERROR, null, false)[1].equals("Open to turn TX on"), "an error without a reason");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
