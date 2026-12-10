package radio.yl3ask.ft8yl.ft8transmit;
/**
 * Callsign info recorded during a call
 * @author BGY70Z
 * @date 2023-03-20
 */

public class TransmitCallsign {
    private static final String TAG="TransmitCallsign";
    public String callsign;
    public float frequency;
    public int sequential;
    public int snr;
    public int i3;
    public int n3;
    public String dxcc;
    public int cqZone;
    public int itu;

    public TransmitCallsign(int i3,int n3,String callsign, int sequential) {
        this.callsign = callsign;
        this.sequential = sequential;
        this.i3=i3;
        this.n3=n3;
    }

    public TransmitCallsign(int i3,int n3,String callsign, float frequency
            , int sequential, int snr) {
        this.callsign = callsign;
        this.frequency = frequency;
        this.sequential = sequential;
        this.snr = snr;
        this.i3=i3;
        this.n3=n3;

    }

    /**
     * An empty target callsign or CQ means there is no target
     * @return whether there is a target callsign
     */
    public boolean haveTargetCallsign(){
        if (callsign==null){
            return false;
        }
        return !callsign.equals("CQ");
    }

    /** A received report describes our signal; the decode SNR describes theirs. */
    public boolean observeSnr(String sender, int decodedSnr) {
        if (callsign == null || sender == null || !callsign.equalsIgnoreCase(sender)) return false;
        snr = decodedSnr;
        return true;
    }

    /**
     * The report as sent: sign and two digits like WSJT-X ("-07", "+05"), clamped to -30..+30;
     * the packer stores 35 + dB, so anything below -35 would wrap to a garbage report.
     */
    public String getSnr(){
        return String.format(java.util.Locale.ROOT, "%+03d", Math.max(-30, Math.min(30, snr)));
    }
}
