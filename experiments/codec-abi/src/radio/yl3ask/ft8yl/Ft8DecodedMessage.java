package radio.yl3ask.ft8yl;
public class Ft8DecodedMessage {
 public int i3,n3,snr; public float time_sec,freq_hz; public String callsignFrom="",callsignTo="",maidenGrid="",report=""; public boolean isMyCall;
 public Ft8DecodedMessage(String f,String t,String g,String r,float hz,int snr,float time,boolean mine){callsignFrom=f;callsignTo=t;maidenGrid=g;report=r;freq_hz=hz;this.snr=snr;time_sec=time;isMyCall=mine;}
}
