package radio.yl3ask.ft8yl.ft8transmit;

public final class SignalReportTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        TransmitCallsign target = new TransmitCallsign(0, 0, "K1ABC", 1500, 1, -33);
        // An interrupted contact has the old placeholder. A report in the
        // received message (for example R-07) describes our transmitted signal;
        // the decoder's SNR is the report that must be sent back.
        check(SignalReportSelection.observeReply(target, "K1ABC", true, 0, 1, -12),
              "reply from the target was not selected");
        check("R-12".equals("R" + target.getSnr()), "reply sent a stale or received report");

        check(!SignalReportSelection.observeReply(target, "W1XYZ", true, 0, 1, 4),
              "another sender was selected");
        check(!SignalReportSelection.observeReply(target, "K1ABC", false, 0, 1, 5),
              "message addressed elsewhere was selected");
        check(!SignalReportSelection.observeReply(target, "K1ABC", true, 1, 1, 6),
              "same-slot message was selected");
        check(!SignalReportSelection.observeReply(target, null, true, 0, 1, 7),
              "message without sender was selected");
        check(!SignalReportSelection.observeReply(null, "K1ABC", true, 0, 1, 8),
              "reply without a target was selected");
        check("-12".equals(target.getSnr()), "irrelevant message changed the report");

        check(SignalReportSelection.observeReply(target, "K1ABC", true, 0, 1, 3),
              "new reply from target was not selected");
        check("+03".equals(target.getSnr()), "positive decode SNR was not used");
    }
}
