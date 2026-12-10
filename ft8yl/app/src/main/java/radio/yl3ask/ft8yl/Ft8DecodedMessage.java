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
	public static Ft8DecodedMessage[] decodeFromVoice(java.nio.ByteBuffer voiceBuf, int max, int decode_mode, boolean is_ft4) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.decodeFromVoice(voiceBuf, max, decode_mode, is_ft4); } //fast (fewest) 0 / balanced (default) 1 / deep (most) 2
	

	//Generate FT8 tones (native C)
	//public static native float[] generateFt8(Ft8Message msg, float frequency);
	
	// Two-argument version: fetches sample_rate, then calls the native method
    /*public static float[] generateFt8(Ft8Message msg, float frequency) {
        int sampleRate = sample_rate;  
        return generateFt8(msg, frequency, sampleRate);
    }*/
	
	
	private static final int FTX_LDPC_K = 91;
	public static final int FTX_LDPC_K_BYTES = (FTX_LDPC_K + 7) / 8;
	
	
	/**
     * Check whether this is a standard callsign
     *
     * @param callsign callsign
     * @return true if so
     */
    public static boolean checkIsStandardCallsign(String callsign) {
        String temp;
        if (callsign.endsWith("/P") || callsign.endsWith("/R")){
            temp=callsign.substring(0,callsign.length()-2);
        }else {
            temp=callsign;
        }
        //FT8 definition: a standard amateur callsign is a 1-2 char prefix (at least one a letter), then one digit and a suffix of up to three letters.
        return temp.matches("[A-Z0-9]?[A-Z0-9][0-9][A-Z][A-Z0-9]?[A-Z]?");
    }
	
	/**
     * Check whether this is a signal report
     *
     * @param extraInfo extra info
     * @return true if so
     */
    private static boolean checkIsReport(String extraInfo) {
        if (extraInfo.equals("73") || extraInfo.equals("RRR")
                || extraInfo.equals("RR73")||extraInfo.equals("")) {
            return false;
        }
        return !extraInfo.trim().matches("[A-Z][A-Z][0-9][0-9]");
    }
	
	public static byte[] generateA91(Ft8Message msg,boolean hasModifier){
        if (msg.callsignFrom.length()<3){
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.callsign_error));
            return null;
        }
        // First pack the text into a 12-byte binary message
        byte[] packed = new byte[FTX_LDPC_K_BYTES];
        //strip "<>"
        msg.callsignTo = msg.callsignTo.replace("<", "").replace(">", "");
        msg.callsignFrom = msg.callsignFrom.replace("<", "").replace(">", "");
        if (hasModifier) {
            msg.modifier = GeneralVariables.toModifier;//modifier
        }else {
            msg.modifier="";
        }


        //Use non-standard callsign i3=4 when:
        //1. FROMCALL is non-standard, and 2 or 3 holds
        //2. extra info is a grid, RR73, RRR or 73
        //3.CQ,QRZ,DE



        if (msg.i3 != 0) {//only i3=1, i3=2, i3=4, i3=0 && n3=0 supported
            if (!checkIsStandardCallsign(msg.callsignFrom)
                    && (!checkIsReport(msg.extraInfo) || msg.checkIsCQ())) {
                msg.i3 = 4;
            //} else if (msg.callsignFrom.endsWith("/P")||(msg.callsignTo.endsWith("/P"))) {
            } else if (msg.callsignFrom.endsWith("/P")//if the target has /P, follow the target; otherwise follow whether the sender has /P
                    ||(msg.callsignTo.endsWith("/P")&&(!msg.callsignFrom.endsWith("/P")))) {
                msg.i3 = 2;
            } else {
                msg.i3 = 1;
            }
        }

        if (msg.i3 == 1 || msg.i3 == 2) {
            packed = FT8Package.generatePack77_i1(msg);
        } else if (msg.i3 == 4) {//non-standard callsign
            packed = FT8Package.generatePack77_i4(msg);
        } else {
            packFreeTextTo77(msg.getMessageText(), packed);
        }

        return packed;
    }
	
	
	public static float[] generateFt8(Ft8Message msg, float frequency, int sample_rate, boolean is_ft4) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.generateFt8(msg, frequency, sample_rate, is_ft4); }
	
	public static int packFreeTextTo77(String text, byte[] out) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.packFreeTextTo77(text, out); }	

	// native method wrappers
    public static int[] computeHashes(String callsign) { return com.bg7yoz.ft8cn.Ft8DecodedMessage.computeHashes(callsign); }	
	
	// Spectrum
	//public static native void getFFTDataInt(float[] data, int fftData[]);
	//public static native void getFFTDataIntDeNoise(float[] data, int fftData[]);
	public static void getFFTDataInt(float[] data, int[] fftData, boolean denoise) { com.bg7yoz.ft8cn.Ft8DecodedMessage.getFFTDataInt(data, fftData, denoise); }

}



