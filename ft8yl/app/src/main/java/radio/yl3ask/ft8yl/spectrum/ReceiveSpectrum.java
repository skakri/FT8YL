package radio.yl3ask.ft8yl.spectrum;

/** How demodulated mono audio relates to the receiver dial. */
public enum ReceiveSpectrum {
    UPPER(1), LOWER(-1), BROADCAST(0), AUDIO(0);

    /** Zero means audio frequencies cannot be mapped to a unique RF frequency. */
    public final int sideband;

    ReceiveSpectrum(int sideband) {
        this.sideband = sideband;
    }

    public static ReceiveSpectrum fromMode(String mode) {
        if (mode == null) return AUDIO;
        switch (mode) {
            case "USB": case "PKTUSB": return UPPER;
            case "LSB": case "PKTLSB": return LOWER;
            case "AM": case "AMS": case "AMN":
            case "FM": case "FMN": case "WFM": return BROADCAST;
            // CW and CWR also need the receiver's pitch and BFO offset.
            default: return AUDIO;
        }
    }

    public int spanHz(boolean phone) {
        return phone && this == BROADCAST ? 5000 : 3000;
    }
}
