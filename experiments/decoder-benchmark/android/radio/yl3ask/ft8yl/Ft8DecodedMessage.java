package radio.yl3ask.ft8yl;
import java.nio.ByteBuffer;
public class Ft8DecodedMessage {
    public int i3, n3, snr;
    public float time_sec, freq_hz;
    public String callsignFrom="", callsignTo="", maidenGrid="", report="";
    public boolean isMyCall;
    public Ft8DecodedMessage() { }
    public Ft8DecodedMessage(String from,String to,String grid,String report,float freq,int snr,float time,boolean mine) {
        this.callsignFrom=from;this.callsignTo=to;this.maidenGrid=grid;this.report=report;this.freq_hz=freq;this.snr=snr;this.time_sec=time;this.isMyCall=mine;
    }
    public static native Ft8DecodedMessage[] decodeFromVoice(ByteBuffer buffer,int max,int mode,boolean ft4);
}
