package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import java.lang.reflect.Proxy;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.OnDoTransmitted;
import radio.yl3ask.ft8yl.timer.UtcTimer;

/**
 * Each calling entry point against the real transmitter: one user action is one target change,
 * and Hunt is never touched.
 */
public final class CallingCommandsTest {
    private static final String ME = "YL3ASK", DX = "DL1ABC";
    private static FT8TransmitSignal signal;
    private static CallingCommands calls;

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void fresh() {
        preferences().myCallsign = ME;
        preferences().myMaidenheadGrid = "KO26";
        preferences().autoFollowCQ = true;
        preferences().huntCallsCq = true;
        preferences().synFrequency = false;
        RadioState.openSession();
        UtcTimer.now = 14000; // past the latest start: transmitNow only reports the missed slot
        OnDoTransmitted transmitted = (OnDoTransmitted) Proxy.newProxyInstance(
                OnDoTransmitted.class.getClassLoader(), new Class<?>[]{OnDoTransmitted.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        signal = new FT8TransmitSignal(new DatabaseOpr(), transmitted, record -> { });
        calls = new CallingCommands(() -> signal);
    }

    private static Ft8Message rx(String to, String from, String extra, long utc) {
        Ft8Message message = new Ft8Message(1, 0, to, from, extra);
        message.utcTime = utc;
        message.snr = -7;
        message.freq_hz = 1200;
        return message;
    }

    private static int targets() { return signal.mutableToCallsign.posts; }

    private static String target() { return signal.mutableToCallsign.getValue().callsign; }

    public static void main(String[] args) {
        // A new transmitter already shows its CQ message (the TX shelf's message line).
        fresh();
        check(signal.functionList.size() == 1 && signal.functionList.get(0).getFunctionMessage().startsWith("CQ " + ME)
                && signal.functionList.get(0).isCurrentOrder(), "a new transmitter had no CQ message: " + (signal.functionList.isEmpty() ? "none" : signal.functionList.get(0).getFunctionMessage() + " current=" + signal.functionList.get(0).isCurrentOrder()));
        // Call buttons, menus and the map popup: TX on.
        fresh();
        Ft8Message cq = rx("CQ", DX, "KO26", 0);
        int slot = signal.sequential, before = targets();
        java.util.List<?> shown = signal.functionList; // what the TX shelf is iterating on the main thread
        calls.callSender(cq);
        check(shown.size() == 1, "calling rebuilt the message list the shelf was reading (" + shown.size() + " rows)");
        check(targets() == before + 1, "call now changed the target " + (targets() - before) + " times");
        check(DX.equals(target()) && signal.isActivated(), "call now did not call the sender with TX on");
        check(signal.sequential == slot, "calling moved us out of the slot opposite the sender");
        before = targets();
        calls.callSender(cq); // the same action again is handled again, not merged away
        check(targets() == before + 1, "a repeated call was not handled on its own");

        // Swipe to call: the slot opposite the sender.
        fresh();
        Ft8Message heard = rx("CQ", DX, "KO26", 15000); // sent in slot 1
        before = targets();
        calls.callSender(heard);
        check(targets() == before + 1 && DX.equals(target()), "swipe changed the target other than once");
        check(signal.sequential == 0, "swipe did not answer in the opposite slot");
        check(signal.isActivated(), "swipe did not turn TX on");
        before = targets();
        calls.callSender(new Ft8Message(0, 0, "CQ", DX, "FREE TEXT"));
        check(targets() == before, "free text was called");

        // Call the station a message was addressed to.
        fresh();
        Ft8Message exchange = rx("OH2XYZ", DX, "KP20", 0);
        before = targets();
        calls.callTarget(exchange);
        check(targets() == before + 1 && "OH2XYZ".equals(target()), "call target did not call the addressee once");

        // Reply: the sender, from the step the message asks for.
        fresh();
        Ft8Message report = rx(ME, DX, "-10", 0);
        before = targets();
        calls.reply(report);
        check(targets() == before + 1 && DX.equals(target()), "reply changed the target other than once");

        // A typed callsign is a manual override with no message behind it.
        fresh();
        before = targets();
        calls.callStation("oh2xyz");
        check(targets() == before + 1 && "OH2XYZ".equals(target()), "a typed call changed the target other than once");
        check(signal.isActivated(), "a typed call did not turn TX on");

        // Enable TX: CQ moves to the next slot, a station is resumed, off changes nothing.
        fresh();
        before = targets();
        calls.toggleTransmit();
        check(signal.isActivated() && targets() == before + 1 && "CQ".equals(target()), "enabling did not call CQ once");
        before = targets();
        calls.toggleTransmit();
        check(!signal.isActivated() && targets() == before, "disabling changed the target");
        calls.callStation(DX);
        calls.toggleTransmit(); // off
        before = targets();
        calls.toggleTransmit(); // on again: resume
        check(signal.isActivated() && DX.equals(target()) && targets() == before + 1, "enabling did not resume the station");

        check(preferences().autoFollowCQ, "a calling command changed Hunt");
        callingLeavesFreeText();
        deliberateActionsRenewTheWatchdog();
        callableView();
        System.out.println("Calling command tests passed");
    }

    /** Whoever is called gets their message, not the free text that was selected before. */
    private static void callingLeavesFreeText() {
        java.util.Map<String, Runnable> calling = new java.util.LinkedHashMap<>();
        calling.put("call sender", () -> calls.callSender(rx("CQ", DX, "KO26", 0)));
        calling.put("call target", () -> calls.callTarget(rx("OH2XYZ", DX, "KP20", 0)));
        calling.put("reply", () -> calls.reply(rx(ME, DX, "-10", 0)));
        calling.put("call station", () -> calls.callStation(DX));
        calling.put("CQ", () -> calls.callCQ());
        calling.put("go on", () -> calls.goOn());
        calling.forEach((name, action) -> {
            fresh();
            calls.selectFreeText("TEST ABC");
            check(signal.isTransmitFreeText(), "free text was not selected");
            action.run();
            check(!signal.isTransmitFreeText(), name + " would still send the free text");
        });
    }

    /** Every operating command restarts the time left; nothing else does, and only some turn TX on. */
    private static void deliberateActionsRenewTheWatchdog() {
        Ft8Message cq = rx("CQ", DX, "KO26", 0), report = rx(ME, DX, "-10", 0);
        java.util.Map<String, Runnable> renewing = new java.util.LinkedHashMap<>();
        renewing.put("call sender", () -> calls.callSender(cq));
        renewing.put("call target", () -> calls.callTarget(rx("OH2XYZ", DX, "KP20", 0)));
        renewing.put("reply", () -> calls.reply(report));
        renewing.put("call station", () -> calls.callStation(DX));
        renewing.put("CQ", () -> calls.callCQ());
        renewing.put("go on", () -> calls.goOn());
        renewing.put("slot", () -> calls.switchSlot());
        renewing.put("message", () -> calls.selectMessage(6));
        renewing.put("free text", () -> calls.selectFreeText("TNX 73"));
        renewing.put("tone", () -> calls.setTone(1700));
        renewing.put("presence", () -> calls.confirmPresence());
        java.util.Set<String> enabling = java.util.Set.of("call sender", "call target", "reply", "call station");
        renewing.forEach((name, action) -> {
            fresh();
            calls.toggleTransmit();
            check(signal.watchdog.remainingMs() == 180_000, "enabling TX did not start the watchdog");
            android.os.SystemClock.now += 170_000;
            action.run();
            check(signal.isActivated() && signal.watchdog.remainingMs() == 180_000, name + " did not renew the watchdog");
            // Time is up, whether or not the timer has noticed: only a call turns TX back on.
            android.os.SystemClock.now += 180_000;
            action.run();
            check(signal.isActivated() == enabling.contains(name), name + " after the watchdog left TX " + signal.isActivated());
            fresh();
            action.run();
            check(signal.isActivated() == enabling.contains(name), name + " with TX off left TX " + signal.isActivated());
            signal.setActivated(false);
        });
        fresh();
        calls.toggleTransmit();
        android.os.SystemClock.now += 100_000;
        calls.hide(cq);
        signal.announceSlot();
        signal.parseMessages(0, java.util.List.of(report), preferences(), RadioState.current());
        signal.followRadio();
        signal.setActivated(true); // already on
        check(signal.watchdog.remainingMs() == 80_000, "something else renewed the watchdog");
        calls.stop();
        check(!signal.isActivated() && !signal.watchdog.hasExpired(), "Stop was taken for an expiration");
    }

    private static boolean shows(Ft8Message message) { return CallingCommands.inCallableView(message); }

    /** The Callable view: stations we could call now, and everything that involves us or a followed station. */
    private static void callableView() {
        fresh();
        GeneralVariables.followCallsign.add("OH2XYZ");
        GeneralVariables.addExcludedCallsigns("R1");
        check(shows(rx("CQ", DX, "KO26", 0)), "CQ");
        check(shows(rx("CQ DX", DX, "KO26", 0)), "directed CQ");
        check(shows(rx("G4ABC", DX, "73", 0)), "73 to someone else");
        check(shows(rx("G4ABC", DX, "RR73", 0)), "RR73 to someone else");
        check(!shows(rx("G4ABC", DX, "RRR", 0)), "RRR still waits for a 73");
        check(!shows(rx("G4ABC", DX, "-10", 0)), "someone else's report");
        check(shows(rx(ME, DX, "KO26", 0)), "a grid to us");
        check(shows(rx(ME, DX, "-10", 0)), "a report to us");
        check(shows(rx("G4ABC", "OH2XYZ", "-10", 0)), "from a followed station");
        check(shows(rx("OH2XYZ", DX, "-10", 0)), "to a followed station");
        check(!shows(rx("CQ", "R1AAA", "KO59", 0)), "excluded prefix");
        check(!shows(rx("CQ", "<R1AAA>", "KO59", 0)), "excluded prefix behind a resolved hash");
        check(!shows(rx("CQ", "<...>", "", 0)), "a CQ nobody can answer");
        check(!shows(rx("<...>", DX, "-10", 0)), "a report to an unresolved addressee");
        check(!shows(rx(null, DX, "-10", 0)), "no addressee");
        Ft8Message sent = rx("G4ABC", ME, "-10", 0);
        sent.isTransmitRow = true;
        check(shows(sent), "our own transmission");
        GeneralVariables.followCallsign.remove("OH2XYZ");
        GeneralVariables.addExcludedCallsigns("");
    }
}
