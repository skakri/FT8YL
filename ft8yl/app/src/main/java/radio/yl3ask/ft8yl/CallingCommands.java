package radio.yl3ask.ft8yl;

import java.util.function.Consumer;
import java.util.function.Supplier;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;

/**
 * What the calling screens, map popups and tracker can ask of the transmitter. Each user action
 * changes the target once. An action that turns TX on also records its message in the Calling
 * list, unless the message is already there. None of them changes Auto (autoFollowCQ).
 */
public final class CallingCommands {
    private final Supplier<FT8TransmitSignal> transmitter;
    private final MessageHistory calling;
    private final Consumer<Ft8Message> addToCalling;

    /** {@code addToCalling} adds a row to {@code calling} and shows it. */
    public CallingCommands(Supplier<FT8TransmitSignal> transmitter, MessageHistory calling,
                           Consumer<Ft8Message> addToCalling) {
        this.transmitter = transmitter;
        this.calling = calling;
        this.addToCalling = addToCalling;
    }

    /** Null before the session has built its transmitter, and after it closed. */
    private FT8TransmitSignal transmitter() { return transmitter.get(); }

    /** Telemetry, free text, unresolved hashes and our own messages have no one to call. */
    public static boolean callable(Ft8Message message) {
        return message != null && !"<...>".equals(message.getCallsignFrom())
                && !GeneralVariables.checkIsMyCallsign(message.getCallsignFrom())
                && !(message.i3 == 0 && (message.n3 == 0 || message.n3 == 5));
    }

    /** A user call: TX on (recording the message if it was off) and the watchdog restarted. */
    private FT8TransmitSignal arm(Ft8Message message) {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return null;
        if (!tx.isActivated()) {
            tx.setActivated(true);
            if (message != null && !calling.contains(message)) addToCalling.accept(message);
        }
        GeneralVariables.resetLaunchSupervision();
        return tx;
    }

    /** Call the sender at once, keeping our slot (call buttons and menus). */
    public void callNow(Ft8Message message) {
        FT8TransmitSignal tx = arm(message);
        if (tx == null) return;
        tx.setTransmit(message.getFromCallTransmitCallsign(), 1, message.extraInfo);
        tx.transmitNow();
    }

    /** Call the sender in the slot opposite theirs, on their tone if synced (swipe to call). */
    public void callSender(Ft8Message message) {
        if (!callable(message)) return;
        FT8TransmitSignal tx = arm(message);
        if (tx == null) return;
        tx.callToCallSign(message.getCallsignFrom(), message.getSequence() % 2, true, message.snr, message.freq_hz);
        tx.transmitNow();
    }

    /** Call the station the message was addressed to, in the slot opposite to it. */
    public void callTarget(Ft8Message message) {
        FT8TransmitSignal tx = arm(message);
        if (tx == null) return;
        tx.callToCallSign(message.getCallsignTo(), (message.getSequence() + 1) % 2, true, message.snr, message.freq_hz);
        tx.transmitNow();
    }

    /** Answer the message from the step it asks for. */
    public void reply(Ft8Message message) {
        FT8TransmitSignal tx = arm(message);
        if (tx == null) return;
        tx.replyTo(message);
        tx.transmitNow();
    }

    /** Call a typed callsign: a manual override with no message behind it. */
    public void callStation(String callsign) {
        FT8TransmitSignal tx = arm(null);
        if (tx == null) return;
        tx.selectStation(callsign.toUpperCase());
        tx.transmitNow();
    }

    /**
     * The Enable TX button. Turning on resumes the station being called, or calls CQ in the next
     * slot; turning off stops. Auto is a separate setting and stays as it is.
     */
    public void toggleTransmit() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        if (tx.isActivated()) {
            tx.setActivated(false);
            return;
        }
        if (tx.isCallingCQ()) tx.restTransmittingAndChangeSeq();
        else tx.resumeCalling();
        tx.setActivated(true);
        GeneralVariables.resetLaunchSupervision();
    }

    /** Stop this transmission; TX stays on for the next slot. */
    public void pause() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        tx.setTransmitting(false);
        GeneralVariables.resetLaunchSupervision();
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
        GeneralVariables.resetLaunchSupervision();
    }

    /** Stop calling a station and call CQ. */
    public void callCQ() {
        FT8TransmitSignal tx = transmitter();
        if (tx == null) return;
        tx.selectCQ();
        GeneralVariables.resetLaunchSupervision();
    }

    /** Hide a station: off the lists and out of automatic calling for a while. */
    public void hide(Ft8Message message) {
        FT8TransmitSignal tx = transmitter();
        if (tx != null && message != null && !message.isTransmitRow) tx.hideCallsign(message.getCallsignFrom());
    }
}
