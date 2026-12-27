package radio.yl3ask.ft8yl;

import java.util.function.Supplier;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.Heard;

/**
 * What the operator can ask of the transmitter, from any screen. Only these renew the operator
 * watchdog: automatic sequencing must never go through here. Each user action
 * changes the target once. None of them changes Hunt (autoFollowCQ).
 */
public final class CallingCommands {
    private final Supplier<FT8TransmitSignal> transmitter;

    public CallingCommands(Supplier<FT8TransmitSignal> transmitter) { this.transmitter = transmitter; }

    /** Null before the session has built its transmitter, and after it closed. */
    private FT8TransmitSignal transmitter() { return transmitter.get(); }

    /** Telemetry, free text, unresolved hashes and our own messages have no one to call. */
    public static boolean callable(Ft8Message message) {
        return message != null && !message.getCallsignFrom().contains("...")
                && !GeneralVariables.checkIsMyCallsign(message.getCallsignFrom())
                && !(message.i3 == 0 && (message.n3 == 0 || message.n3 == 5));
    }

    /**
     * The Decode list's Callable view: stations free to call (CQ, or ending a contact with RR73 or 73),
     * and everything to or from us or a followed station. Excluded prefixes are left out.
     */
    public static boolean inCallableView(Ft8Message message) {
        String from = message.getCallsignFrom();
        if (message.isTransmitRow || GeneralVariables.checkIsMyCallsign(from)) return true;
        if (message.callsignTo == null) return false;
        String to = message.getCallsignTo();
        return (GeneralVariables.checkIsMyCallsign(to)
                || GeneralVariables.callsignInFollow(from) || GeneralVariables.callsignInFollow(to)
                || (callable(message) && (message.checkIsCQ() || Heard.isFinal(message.extraInfo))))
                && !GeneralVariables.checkIsExcludeCallsign(from);
    }

    /** A call goes out as itself, not as the free text selected before. */
    private static void leaveFreeText(FT8TransmitSignal tx) {
        if (tx.isTransmitFreeText()) tx.setTransmitFreeText(false);
    }

    /** A user call: TX on, with the watchdog restarted. */
    private FT8TransmitSignal arm() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return null;
        leaveFreeText(tx);
        if (!tx.watchdog.renew()) tx.setActivated(true);
        return tx;
    }

    /** Call the sender in the slot opposite theirs, on their tone if synced (swipe, buttons and menus). */
    public void callSender(Ft8Message message) {
        if (!callable(message)) return;
        FT8TransmitSignal tx = arm();
        if (tx == null) return;
        tx.callToCallSign(message.getCallsignFrom(), message.getSequence() % 2, true, message.snr, message.freq_hz);
        tx.transmitNow();
    }

    /** Call the station the message was addressed to, in the slot opposite to it. */
    public void callTarget(Ft8Message message) {
        FT8TransmitSignal tx = arm();
        if (tx == null) return;
        tx.callToCallSign(message.getCallsignTo(), (message.getSequence() + 1) % 2, true, message.snr, message.freq_hz);
        tx.transmitNow();
    }

    /** Answer the message from the step it asks for. */
    public void reply(Ft8Message message) {
        FT8TransmitSignal tx = arm();
        if (tx == null) return;
        tx.replyTo(message);
        tx.transmitNow();
    }

    /** Call a typed callsign: a manual override with no message behind it. */
    public void callStation(String callsign) {
        FT8TransmitSignal tx = arm();
        if (tx == null) return;
        tx.selectStation(callsign.toUpperCase());
        tx.transmitNow();
    }

    /**
     * The Enable TX button. Turning on resumes the station being called, answers one that
     * is waiting, or calls CQ in the next slot; turning off stops. Hunt is a separate setting and stays as it is.
     */
    public void toggleTransmit() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        if (tx.isActivated()) {
            tx.setActivated(false);
            return;
        }
        if (tx.hasNobodyToAnswer()) tx.restTransmittingAndChangeSeq();
        else tx.resumeCalling();
        tx.setActivated(true);
    }

    /** Turn TX off, e.g. when the receiver stops. */
    public void stop() {
        FT8TransmitSignal tx = transmitter();
        if (tx != null) tx.setActivated(false);
    }

    /** Call in the other slot. */
    public void switchSlot() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        tx.selectSlot(1 - tx.sequential);
        tx.watchdog.renew();
    }

    /** Stop calling a station and call CQ. */
    public void callCQ() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        leaveFreeText(tx);
        tx.selectCQ();
        tx.watchdog.renew();
    }

    /** While a contact finishes: start the next one, which goes out after it. */
    public void goOn() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        leaveFreeText(tx);
        tx.goOn();
        tx.watchdog.renew();
    }

    /** Send this message (1 to 6) of the sequence next. */
    public void selectMessage(int order) {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        tx.setTransmitFreeText(false);
        tx.selectMessage(order);
        tx.watchdog.renew();
    }

    /** Send this free text instead of the sequence. */
    public void selectFreeText(String text) {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        tx.setTransmitFreeText(true);
        tx.setFreeText(text);
        tx.watchdog.renew();
    }

    /** Transmit on this audio frequency. */
    public void setTone(float hz) {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        tx.setBaseFrequency(hz);
        tx.watchdog.renew();
    }

    /** The operator is here. Changes nothing else, and does not turn TX back on once time is up. */
    public void confirmPresence() {
        FT8TransmitSignal tx = transmitter();
        if (tx != null) tx.watchdog.renew();
    }

    /** Hide a station: off the lists and out of automatic calling for a while. */
    public void hide(Ft8Message message) {
        FT8TransmitSignal tx = transmitter();
        if (tx != null && message != null && !message.isTransmitRow) tx.hideCallsign(message.getCallsignFrom());
    }
}
