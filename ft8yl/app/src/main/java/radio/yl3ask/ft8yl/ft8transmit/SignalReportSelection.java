package radio.yl3ask.ft8yl.ft8transmit;

/** Selects a reply for the current contact and records its measured signal level. */
public final class SignalReportSelection {
    private SignalReportSelection() { }

    public static boolean observeReply(TransmitCallsign target, String sender,
                                       boolean addressedToUs, int receivedSequence,
                                       int transmitSequence, int decodedSnr) {
        if (target == null || target.callsign == null || sender == null
                || !target.callsign.equals(sender) || !addressedToUs
                || receivedSequence == transmitSequence) {
            return false;
        }
        return target.observeSnr(sender, decodedSnr);
    }
}
