package radio.yl3ask.ft8yl.ft8signal;
/**
 * Pack symbols according to the FT8 protocol.
 *
 * @author BGY70Z
 * @date 2023-03-20
 * 2025/7/1 avoid a crash when pack_r1_p1 gets fewer than two characters
 */

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.ft8transmit.GenerateFT8;

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;

public class FT8Package {
    private static final String TAG = "FT8Package";
    public static final int NTOKENS = 2063592;
    public static final int MAX22 = 4194304;
    public static final int MAXGRID4 = 32400;


    private static final String A1 = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String A2 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String A3 = "0123456789";
    private static final String A4 = " ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String A5 = " 0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ/";

    //static {
    //    System.loadLibrary("ft8cn");
    //}


    /**
     * Build the 77-bit packet for an i3=4 non-standard message.
     * @param message message
     * @return packet
     */
    public static byte[] generatePack77_i4(Ft8Message message) {

        String toCall = message.callsignTo.replace("<", "").replace(">", "");
        String fromCall = message.callsignFrom.replace("<", "").replace(">", "");
        int hash12;
		
		
        if (message.checkIsCQ()) {//for CQ, add the hash of my own callsign
			int[] hashes = Ft8DecodedMessage.computeHashes(fromCall);
            //hash12 = getHash12(fromCall);
			hash12 = hashes[1];
        } else {
			int[] hashes = Ft8DecodedMessage.computeHashes(toCall);
            //hash12 = getHash12(toCall);
			hash12 = hashes[1];
        }
        if (fromCall.length() > 11) {//non-standard callsigns are at most 11 characters
            fromCall = fromCall.substring(0, 11);
        }

        byte[] data = new byte[10];
        long n58 = 0;
        for (int i = 0; i < fromCall.length(); i++) {
            n58 = n58 * 38 + A5.indexOf(fromCall.charAt(i));
        }
        //n58=3479529522318088L;

        data[0] = (byte) ((hash12 & 0x00000fff) >> 4);
        data[1] = (byte) ((hash12 & 0x0000000f) << 4);
        data[1] = (byte) (data[1] | ((n58 & 0x0fff_ffff_ffff_ffffL) >> 54));
        data[2] = (byte) (((n58 & 0x00ff_ffff_ffff_ffffL) >> 54 - 8));
        data[3] = (byte) (((n58 & 0x0000_ffff_ffff_ffffL) >> 54 - 8 - 8));
        data[4] = (byte) (((n58 & 0x0000_00ff_ffff_ffffL) >> 54 - 8 - 8 - 8));
        data[5] = (byte) (((n58 & 0x0000_0000_ffff_ffffL) >> 54 - 8 - 8 - 8 - 8));
        data[6] = (byte) (((n58 & 0x0000_0000_00ff_ffffL) >> 54 - 8 - 8 - 8 - 8 - 8));
        data[7] = (byte) (((n58 & 0x0000_0000_0000_ffffL) >> 54 - 48));
        data[8] = (byte) (((n58 & 0x0000_0000_0000_00ffL) << 2));
        //RRR=1,RR73=2,73=3,""=0
        if (message.checkIsCQ()) {
            data[9] = (byte) 0x60;
        } else {
            data[9] = (byte) 0x20;
            switch (message.extraInfo) {
                case "RRR": //r2=1
                    data[8] = (byte) (data[8] & 0xfe);
                    data[9] = (byte) (data[9] | 0x80);
                    break;
                case "RR73": //r2=2
                    data[8] = (byte) (data[8] | 0x01);
                    //data[9] = (byte) (data[9] | 0x00);//data[9] needs no change
                    break;
                case "73": //r2=3
                    data[8] = (byte) (data[8] | 0x01);
                    data[9] = (byte) (data[9] | 0x80);
                    break;
            }
        }

        return data;
    }

    /**
     * Extract the standard callsign from a compound callsign (one containing "/").
     * Use case: both sides have compound callsigns, so the sender (us) must switch to the standard callsign.
     * Logic: split on "/", take the part matching the FT8 standard-callsign regex, otherwise the longest part.
     * @param compoundCallsign compound callsign
     * @return standard callsign
     */
    public static String getStdCall(String compoundCallsign) {
        if (!compoundCallsign.contains("/")) return compoundCallsign;
        String[] callsigns = compoundCallsign.split("/");
        for (String callsign : callsigns) {//extract the standard callsign via regex
            //FT8 definition: a standard amateur callsign is a 1-2 character prefix (at least one a letter), a digit, and a suffix of up to three letters.
            if (callsign.matches("[A-Z0-9]?[A-Z0-9][0-9][A-Z][A-Z0-9]?[A-Z]?")) {
                return callsign;
            }
        }
        //if no standard callsign can be extracted, take the longest part
        int len = 0;
        int index = 0;
        for (int i = 0; i < callsigns.length; i++) {
            if (callsigns[i].length() > len) {
                len = callsigns[i].length();
                index = i;
            }
        }
        return callsigns[index];
    }

    /**
     * i1=1 and i1=2 are, in the FT8 protocol, the standard message and EU VHF message. The only difference:
     * i1=1 messages may carry /R, i1=2 messages may carry /P
     * so the two can be merged into one type.
     *
     * @param message original message
     * @return packet77
     */
    public static byte[] generatePack77_i1(Ft8Message message) {
        String toCall = message.callsignTo.replace("<", "").replace(">", "");
        String fromCall = message.callsignFrom.replace("<", "").replace(">", "");

        if (message.checkIsCQ() && message.modifier != null) {//add the modifier
            if (message.modifier.length() > 0) {
                toCall = toCall + " " + message.modifier;
            }
        }

        //strip a trailing /P or /R from the callsign
        if (toCall.endsWith("/P") || toCall.endsWith("/R")) {
            toCall = toCall.substring(0, toCall.length() - 2);
        }

        if (fromCall.endsWith("/P") || fromCall.endsWith("/R")) {
            fromCall = fromCall.substring(0, fromCall.length() - 2);
//            fromCall = message.callsignFrom.substring(0, message.callsignFrom.length() - 2);
        }

        //when both sides have compound or non-standard callsigns (with /), my callsign becomes the standard one
        if ((toCall.contains("/")) && fromCall.contains("/")) {
            fromCall = getStdCall(fromCall);//extract the standard callsign from the compound one
            // fromCall = fromCall.substring(0, fromCall.indexOf("/"));
        }
        byte r1_p1=pack_r1_p1(message.callsignTo);

        byte r2_p2;
        //if both sides have suffixes of different types, clear r1/p1 and follow the sender's suffix
        if ((message.callsignFrom.endsWith("/R")&&message.callsignTo.endsWith("/P"))
            ||(message.callsignFrom.endsWith("/P")&&message.callsignTo.endsWith("/R"))){
            r2_p2=0;
        }else {
            r2_p2 = pack_r1_p1(message.getCallsignFrom());
        }


        byte[] data = new byte[12];
        data[0] = (byte) ((pack_c28(toCall) & 0x0fffffff) >> 20);
        data[1] = (byte) ((pack_c28(toCall) & 0x00ffffff) >> 12);
        data[2] = (byte) ((pack_c28(toCall) & 0x0000ffff) >> 4);
        data[3] = (byte) ((pack_c28(toCall) & 0x0000000f) << 4);
        //data[3] = (byte) (data[3] | (pack_r1_p1(message.callsignTo) << 3));
        data[3] = (byte) (data[3] | (r1_p1 << 3));
        data[3] = (byte) (data[3] | (pack_c28(fromCall) & 0x00fffffff) >> 25);


        data[4] = (byte) ((pack_c28(fromCall) & 0x003ffffff) >> 25 - 8);
        data[5] = (byte) ((pack_c28(fromCall) & 0x00003ffff) >> 25 - 8 - 8);
        data[6] = (byte) ((pack_c28(fromCall) & 0x0000003ff) >> 25 - 8 - 8 - 8);
        data[7] = (byte) ((pack_c28(fromCall) & 0x0000000ff) << 7);


        data[7] = (byte) (data[7] | (r2_p2) << 6);
        //data[7] = (byte) (data[7] | (pack_r1_p1(message.getCallsignFrom())) << 6);
        data[7] = (byte) (data[7] | (pack_R1_g15(message.extraInfo) & 0x0ffff) >> 10);
        data[8] = (byte) ((pack_R1_g15(message.extraInfo) & 0x0003fff) >> 2);
        data[9] = (byte) ((pack_R1_g15(message.extraInfo) & 0x00000ff) << 6);
        data[9] = (byte) (data[9] | (message.i3 & 0x3) << 3);
        return data;
    }

    /**
     * Build R1+g15 data (grid or signal report); 16 bits including the leading R1. E.g. R-17:R1=1,-17:R1=0
     *
     * @param grid4 grid or signal report
     * @return R1+g15 data
     */
    public static int pack_R1_g15(String grid4) {
        if (grid4 == null)// only two callsigns, no report or grid
        {
            return MAXGRID4 + 1;
        }
        if (grid4.length() == 0) {// only two callsigns, no report or grid
            return MAXGRID4 + 1;
        }

        // special reports: RRR, RR73, 73
        if (grid4.equals("RRR"))
            return MAXGRID4 + 2;
        if (grid4.equals("RR73"))
            return MAXGRID4 + 3;
        if (grid4.equals("73"))
            return MAXGRID4 + 4;


        // check for a standard 4-character grid
        if (grid4.matches("[A-Z][A-Z][0-9][0-9]")) {
            int igrid4 = grid4.charAt(0) - 'A';
            igrid4 = igrid4 * 18 + (grid4.charAt(1) - 'A');
            igrid4 = igrid4 * 10 + (grid4.charAt(2) - '0');
            igrid4 = igrid4 * 10 + (grid4.charAt(3) - '0');
            return igrid4;
        }


        // check for a signal report: +dd / -dd / R+dd / R-dd
        // signal report range is -30 to 99 dB
        // signal report regex: [R]?[+-][0-9]{1,2}
        String s = grid4;
        if (grid4.charAt(0) == 'R') {
            s = grid4.substring(1);
            int irpt = 35 + Integer.parseInt(s);
            return (MAXGRID4 + irpt) | 0x8000; // R1 = 1
        } else {
			try{
				int irpt = 35 + Integer.parseInt(grid4);
				return (MAXGRID4 + irpt); // R1 = 0
			}catch (NumberFormatException e) {
				Log.e(TAG, "pack_R1_g15: cannot parse as number: "+grid4);
				return MAXGRID4 + 1; // default choice
			}
			
        }

    }

    public static byte pack_r1_p1(String callsign) {
		String base = (callsign != null ? callsign.trim() : "");
		
        String s;
		
		if (base.length() >= 2) {
			s = base.substring(base.length() - 2);
		}else{
			s = "  "; // input shorter than two characters, skip the check
		}
			
		
		
        if (s.equals("/R") || s.equals("/P")) {
            return 1;
        } else {
            return 0;
        }
    }

    /**
     * Build c28 from a callsign. Standard callsigns are without /R or /P. Non-standard callsigns use hash22+2063592;
     *
     * @param callsign callsign
     * @return c28 data
     */
    public static int pack_c28(String callsign) {
        //byte[] data=new byte[]{(byte)0x00,(byte)0x00,(byte)0x00,(byte)0x00};
        switch (callsign) {
            case "DE":
                return 0;
            case "QRZ":
                return 1;
            case "CQ":
                return 2;
        }

        //check for modifiers 000-999,A-Z,AA-ZZ,AAA-ZZZ,AAAA-ZZZZ
        if (callsign.startsWith("CQ ") && callsign.length() > 3) {
            String temp = callsign.substring(3).trim().toUpperCase();
            if (temp.matches("[0-9]{3}")) {
                int i = Integer.parseInt(temp);
                return i + 3;
            }
            if (temp.matches("[A-Z]{1,4}")) {

                int a0 = 0;
                int a1 = 0;
                int a2 = 0;
                int a3 = 0;
                if (temp.length() == 1) {//A-Z
                    a0 = (int) temp.charAt(0) - 65;
                    return a0 + 1004;
                }
                if (temp.length() == 2) {//AA-ZZ
                    a0 = (int) temp.charAt(0) - 65;
                    a1 = (int) temp.charAt(1) - 65;
                    return a0 * 27 + a1 + 1031;
                }
                if (temp.length() == 3) {//AAA-ZZZ
                    a0 = (int) temp.charAt(0) - 65;
                    a1 = (int) temp.charAt(1) - 65;
                    a2 = (int) temp.charAt(2) - 65;
                    return a0 * 27 * 27 + a1 * 27 + a2 + 1760;
                }
                if (temp.length() == 4) {//AAAA-ZZZZ
                    a0 = (int) temp.charAt(0) - 65;
                    a1 = (int) temp.charAt(1) - 65;
                    a2 = (int) temp.charAt(2) - 65;
                    a3 = (int) temp.charAt(3) - 65;
                    return a0 * 27 * 27 * 27 + a1 * 27 * 27 + a2 * 27 + a3 + 21443;
                }
            }
        }


        //format as a standard callsign: 6 chars, digit in position 3
        //c6 may also be non-standard; anything over 6 chars is non-standard
        String c6 = formatCallsign(callsign);
        //check whether it is a standard callsign
		
		
		
        if (!GenerateFT8.checkIsStandardCallsign(callsign)) {//build HASH22+2063592
            //return NTOKENS + getHash22(callsign);
			
			int[] hashes = Ft8DecodedMessage.computeHashes(callsign);
			return NTOKENS + hashes[0];
        }

        //value of the 6-char callsign
        int i0, i1, i2, i3, i4, i5;
        i0 = A1.indexOf(c6.substring(0, 1));
        i1 = A2.indexOf(c6.substring(1, 2));
        i2 = A3.indexOf(c6.substring(2, 3));
        i3 = A4.indexOf(c6.substring(3, 4));
        i4 = A4.indexOf(c6.substring(4, 5));
        i5 = A4.indexOf(c6.substring(5, 6));

        int n28 = i0;
        n28 = n28 * 36 + i1;
        n28 = n28 * 10 + i2;
        n28 = n28 * 27 + i3;
        n28 = n28 * 27 + i4;
        n28 = n28 * 27 + i5;


        return NTOKENS + MAX22 + n28;

    }


    /**
     * Format a standard callsign
     * A standard callsign is 6 chars: prefix of 1-2 letters + 1 digit, suffix of up to 3 letters
     * Formatting:
     * 1. Swaziland prefix: 3DA0XYZ -> 3D0XYZ
     * 2. Guinea prefix: 3XA0XYZ -> QA0XYZ
     * 3. If the 2nd char is a digit, pad with a leading space. A0XYZ->" A0XYZ"
     * 4. Pad suffixes shorter than 3 chars with spaces. BA2BI->"BA2BI "
     *
     * @param callsign callsign
     * @return C28 value as an int
     */
    private static String formatCallsign(String s) {
		if (s == null) s = "";
		String callsign = s.trim().toUpperCase();
		// FT8 needs a fixed 6 characters (assumed 6); pad with spaces if shorter
		final int REQUIRED = 6;
		if (callsign.length() < REQUIRED) {
			callsign = String.format("%-" + REQUIRED + "s", callsign);
		}
	
	
        String c6 = callsign;
        // fix Swaziland prefix: 3DA0XYZ -> 3D0XYZ
        if (callsign.length() > 3 && callsign.substring(0, 4).equals("3DA0") && callsign.length() <= 7) {
            c6 = "3D0" + callsign.substring(4);
            // fix Guinea prefix: 3XA0XYZ -> QA0XYZ
        } else if (callsign.length() > 3 && callsign.substring(0, 3).matches("3X[A-Z]") && callsign.length() <= 7) {
            c6 = "Q" + callsign.substring(2);
        } else {
            // 2nd char a digit and 3rd a letter: pad with a leading space: A0XYZ -> " A0XYZ", except those starting with A6
            if (callsign.substring(0, 3).matches("[A-Z][0-9][A-Z]")) {
                c6 = " " + callsign;
            }
        }

        if (c6.length() < 6) {//if shorter than 6, pad the end with spaces
            for (int i = 0; i < 6 - c6.length() + 1; i++) {
                c6 = c6 + " ";
            }
        }

        return c6;
    }

    //public static native int getHash12(String callsign);


    //public static native int getHash10(String callsign);

    //public static native int getHash22(String callsign);
}
