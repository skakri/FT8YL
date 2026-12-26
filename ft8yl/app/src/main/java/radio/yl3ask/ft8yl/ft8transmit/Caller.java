package radio.yl3ask.ft8yl.ft8transmit;

/** A station that calls us, as the operator sees it when picking whom to answer. */
public final class Caller {
    public enum Status { WORKED, NEW_BAND, NEW_DXCC, NEW }

    public final String callsign;
    /** Empty when we do not know it. */
    public final String grid;
    public final int snr;
    public final Status status;

    Caller(String callsign, String grid, int snr, Status status) {
        this.callsign = callsign;
        this.grid = grid;
        this.snr = snr;
        this.status = status;
    }

    @Override public boolean equals(Object other) {
        return other instanceof Caller && toString().equals(other.toString());
    }

    @Override public int hashCode() { return toString().hashCode(); }

    @Override public String toString() { return callsign + " " + grid + " " + snr + " " + status; }
}
