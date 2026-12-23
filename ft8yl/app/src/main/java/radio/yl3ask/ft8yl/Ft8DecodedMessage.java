/**
 * FT8 decoding core
 *
 * @author BV6LC
 * @date 2025-09-01
 * 
 */

package radio.yl3ask.ft8yl;


import java.util.Arrays;
import java.util.Locale;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.ft8signal.FT8Package;
import radio.yl3ask.ft8yl.ui.ToastMessage;


public class Ft8DecodedMessage {
	public int i3 = 0;
    public int n3 = 0;
	
	public float time_sec;
	
	public String callsignFrom="";
    public String callsignTo="";      // must exist
    public String maidenGrid="";
    public String report="";
    public float freq_hz=0;
    public int snr=-99;
	
	public static int sample_rate=12000;
	//GeneralVariables.audioSampleRate
    
    public boolean isMyCall;
	
	static {
        //System.loadLibrary("ft8cn");
		System.loadLibrary("ft8tw");
		System.loadLibrary("ft8yl_callsigns");
    }
	
	

    public  Ft8DecodedMessage(String callFrom,String callsignTo, String maidenGrid, String report, float freq_hz,int snr,float time_sec,boolean isMyCall) {
        this.callsignFrom = (callFrom == null) ? "" : callFrom;
		this.callsignTo = (callsignTo == null) ? "" : callsignTo;
        this.maidenGrid = (maidenGrid == null) ? "" : maidenGrid;
		
        this.report 	= (report == null) ? "" : report;
		this.freq_hz 	=	freq_hz;
		this.snr 		=	snr;
        this.time_sec 	=	time_sec;
        this.isMyCall 	=	isMyCall;
    }
	
	
	//Decode FT8 tones (native C)
	//public static native Ft8DecodedMessage[]  decodeFromVoice(float[] voice, String[] output, int max);
	//public static native Ft8DecodedMessage[]  decodeFromVoice(java.nio.ByteBuffer voiceBuf, int max, int decode_mode ); //fast (fewest) 0 / balanced (default) 1 / deep (most) 2
	/** Decode depth: fast 0, balanced 1 (default), deep 2. See com.bg7yoz.ft8cn.Ft8DecodedMessage for [slot] and [early]. */
	public static Ft8DecodedMessage[] decodeFromVoice(java.nio.ByteBuffer voiceBuf, int max, int decode_mode, boolean is_ft4,
			long slot, boolean early) {
		return com.bg7yoz.ft8cn.Ft8DecodedMessage.decodeFromVoice(voiceBuf, max, decode_mode, is_ft4, slot, early);
	}
	

	//Generate FT8 tones (native C)
	//public static native float[] generateFt8(Ft8Message msg, float frequency);
	
	// Two-argument version: fetches sample_rate, then calls the native method
    /*public static float[] generateFt8(Ft8Message msg, float frequency) {
        int sampleRate = sample_rate;  
        return generateFt8(msg, frequency, sampleRate);
    }*/
	
	
	private static final int FTX_LDPC_K = 91;
	public static final int FTX_LDPC_K_BYTES = (FTX_LDPC_K + 7) / 8;
	
	

	

	

	
	
	public static float[] generateFt8(Ft8Message msg, float frequency, int sample_rate, boolean is_ft4) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.generateFt8(msg, frequency, sample_rate, is_ft4); }
	
	public static int packFreeTextTo77(String text, byte[] out) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.packFreeTextTo77(text, out); }	

	// native method wrappers
    /** Let the decoder resolve this callsign when a message carries only its hash. */
    public static void saveCallsign(String callsign) { com.bg7yoz.ft8cn.Ft8DecodedMessage.saveCallsign(callsign); }
    public static int[] computeHashes(String callsign) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.computeHashes(callsign); }	
	
	// Spectrum
	public static float getFFTDataInt(float[] data, int[] fftData, float previousNoise, boolean autoFloor) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.getFFTDataInt(data, fftData, previousNoise, autoFloor); }

}



