package radio.yl3ask.ft8yl;
/**
 * Ft8Message holds the decoded result of an FT8 signal:
 * UTC time, SNR, time offset, frequency, score, message text and message hash.
 * ----2022.5.6-----
 * time_sec is probably the time offset; not yet confirmed.
 * 1. For list display, getters return the fields as Strings.
 * -----2022.5.13---
 * 2. Added i3, n3 message types
 * @author BG7YOZ
 * @date 2022.5.6
 */

import android.annotation.SuppressLint;

import androidx.annotation.NonNull;

import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.ft8signal.FT8Package;
import radio.yl3ask.ft8yl.ft8transmit.TransmitCallsign;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.maidenhead.LatLng;

import java.text.SimpleDateFormat;

import java.util.regex.Pattern;
import java.util.regex.Matcher;

public class Ft8Message {
    private static String TAG = "Ft8Message";
    public int i3 = 0;
    public int n3 = 0;
    public int signalFormat = FT8Common.FT8_MODE;//message format (FT8 or FT4)
    public long utcTime;//UTC time
    public boolean isValid;//valid message
    public int snr = 0;//SNR
    public float time_sec = 0;//time offset (s)
    public float freq_hz = 0;//frequency
    public int score = 0;//score
    public int messageHash;//message hash

    public String callsignFrom = null;//calling station
    public String callsignTo = null;//called station

    public String modifier = null;//target modifier, e.g. POTA in CQ POTA BG7YOZ OL50

    //public String extraInfo = null;
	public String extraInfo = "";
    //public String maidenGrid = null;
	public String maidenGrid = "";

    public String rtty_state =null;//RTTY RU (i3=3) state, two letters, e.g. CA, AL
    public int r_flag=0;//R flag for RTTY RU, EU VHF (i3=3, i3=5)
    public int rtty_tu;//TU; flag for RTTY RU (i3=3)
    public int eu_serial;//serial number in EU VHF i3=5
    public String arrl_rac;//Field Day message, ARRL/RAC
    public String arrl_class;//Field Day class
    public String dx_call_to2;//second called station in a DXpedition message

    public int report = -100;//-100 means no signal report
    public long callFromHash10 = 0;//10-bit hash
    public long callFromHash12 = 0;//12-bit hash
    public long callFromHash22 = 0;//22-bit hash
    public long callToHash10 = 0;//10-bit hash
    public long callToHash12 = 0;//12-bit hash
    public long callToHash22 = 0;//22-bit hash
    //private boolean isCallMe = false;//is this message calling me
    public long band;//carrier frequency

    public boolean isEarlyDecode;
    /** A display-only row for our own transmission in progress; never logged or answered. */
    public boolean isTransmitRow;
    /** When the transmission shown by this row ended (elapsedRealtime), 0 while it is on air. */
    public long transmitDoneAt;
    public String fromWhere = null; // sender location, for display
    public String toWhere = null; // receiver location, for display

    public boolean isQSL_Callsign = false;//callsign already worked
	
	public boolean isFollow_Callsign = false;// followed callsign
	
	public boolean isPotaSota = false;// SOTA/POTA

    public static MessageHashMap hashList = new MessageHashMap();


    public boolean fromDxcc = false;
    public boolean fromItu = false;
    public boolean fromCq = false; //
    public boolean toDxcc = false;
    public boolean toItu = false;
    public boolean toCq = false;
	
	public boolean hasCheckedFromLocation = false;

    public LatLng fromLatLng = null;
    public LatLng toLatLng = null;

    public boolean isWeakSignal=false;





    @NonNull
    @SuppressLint({"SimpleDateFormat", "DefaultLocale"})
    @Override
    public String toString() {
        return String.format("%s %d %+4.2f %4.0f  ~  %s Hash : %#06X",
                new SimpleDateFormat("HHmmss").format(utcTime),
                snr, time_sec, freq_hz, getMessageText(), messageHash);
    }

    /**
     * Create a decoded message; the signal format must be given.
     *
     * @param signalFormat
     */
    public Ft8Message(int signalFormat) {
		
        //this.signalFormat = signalFormat;
		
		this.signalFormat = GeneralVariables.isFT4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE;
    }

    public Ft8Message(String callTo, String callFrom, String extraInfo) {
		
        //free text: callTo=CQ, callFrom=MyCall, extraInfo=freeText
        this.callsignTo = callTo.toUpperCase();
        this.callsignFrom = callFrom.toUpperCase();
        this.extraInfo = extraInfo.toUpperCase();
		
		this.signalFormat = GeneralVariables.isFT4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE;

    }

    public Ft8Message(int i3, int n3, String callTo, String callFrom, String extraInfo) {
		
		
		
        this.callsignTo = callTo;
        this.callsignFrom = callFrom;
        this.extraInfo = extraInfo;
        this.i3 = i3;
        this.n3 = n3;
        this.utcTime = UtcTimer.getSystemTime();//for TX display
		
		
		this.signalFormat = GeneralVariables.isFT4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE;
		
    }

    /**
     * Create a decoded message
     *
     * @param message if not null, copy its contents
     */
    public Ft8Message(Ft8Message message) {
		
        if (message != null) {
            //signalFormat = message.signalFormat;
			signalFormat = GeneralVariables.isFT4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE;
			
            utcTime = message.utcTime;
            isValid = message.isValid;
            snr = message.snr;
            time_sec = message.time_sec;
            freq_hz = message.freq_hz;
            score = message.score;
            band = message.band;
			
			

            messageHash = message.messageHash;

            if (message.callsignFrom.equals("<...>")) {//look up in the hash map
                callsignFrom = hashList.getCallsign(new long[]{message.callFromHash10, message.callFromHash12, message.callFromHash22});
            } else {
                callsignFrom = message.callsignFrom;
            }

            if (message.callsignTo.equals("<...>")) {//look up in the hash map
                callsignTo = hashList.getCallsign(new long[]{message.callToHash10, message.callToHash12, message.callToHash22});
            } else {
                callsignTo = message.callsignTo;
            }
            if (message.i3 == 4) {
				int[] hashes = Ft8DecodedMessage.computeHashes(message.callsignFrom);
				
                //hashList.addHash(FT8Package.getHash22(message.callsignFrom), message.callsignFrom);
                //hashList.addHash(FT8Package.getHash12(message.callsignFrom), message.callsignFrom);
                //hashList.addHash(FT8Package.getHash10(message.callsignFrom), message.callsignFrom);
				hashList.addHash(hashes[0], message.callsignFrom);
				hashList.addHash(hashes[1], message.callsignFrom);
				hashList.addHash(hashes[2], message.callsignFrom);
            }

            extraInfo = message.extraInfo;
            maidenGrid = message.maidenGrid;
            report = message.report;
            callToHash10 = message.callToHash10;
            callToHash12 = message.callToHash12;
            callToHash22 = message.callToHash22;
            callFromHash10 = message.callFromHash10;
            callFromHash12 = message.callFromHash12;
            callFromHash22 = message.callFromHash22;


            i3 = message.i3;
            n3 = message.n3;

            //save hash-to-callsign mappings
            hashList.addHash(callToHash10, callsignTo);
            hashList.addHash(callToHash12, callsignTo);
            hashList.addHash(callToHash22, callsignTo);
            hashList.addHash(callFromHash10, callsignFrom);
            hashList.addHash(callFromHash12, callsignFrom);
            hashList.addHash(callFromHash22, callsignFrom);

            //added for RTTY RU (i3=3)
            rtty_tu = message.rtty_tu;
            rtty_state = message.rtty_state;
            r_flag =message.r_flag;
            eu_serial =message.eu_serial;
            //added for Field Day
            arrl_class = message.arrl_class;
            arrl_rac = message.arrl_rac;
            dx_call_to2 = message.dx_call_to2;
			
			// parse SOTA
			this.modifier="";
			if (callsignTo != null) {
				//Pattern pattern = Pattern.compile("^CQ\\s+(.+)", Pattern.CASE_INSENSITIVE);
				Pattern pattern = Pattern.compile("^CQ\\s+(SOTA|POTA|OTA)\\b", Pattern.CASE_INSENSITIVE);
				Matcher matcher = pattern.matcher(callsignTo.trim());
				if (matcher.find()) {
					//this.modifier=matcher.group(1).trim();
					isPotaSota=true;
				}
			}
			
			//isPotaSota=modifier.equalsIgnoreCase("POTA") || modifier.equalsIgnoreCase("SOTA");
			


            //Log.d(TAG, String.format("i3:%d,n3:%d,From:%s,To:%s", i3, n3, getCallsignFrom(), getCallsignTo()));
        }
		
    }

    /**
     * Frequency of the decoded message
     *
     * @return String as a string for display
     */
    @SuppressLint("DefaultLocale")
    public String getFreq_hz() {
        return String.format("%04.0f", freq_hz);
    }

    public String getMessageText(boolean showWeekSignal){
        if (isWeakSignal && showWeekSignal){
            return "*"+getMessageText();
        }else {
            return getMessageText();
        }
    }

    /**
     * Text of the decoded message
     *
     * @return String
     */
    @SuppressLint("DefaultLocale")
    public String getMessageText() { 
		//LogExt.d(TAG , "getMessageText i3="+i3 +" n3:"+n3+" modifier:"+modifier+ " extraInfo:"+extraInfo +" callsignTo:"+callsignTo+" callsignFrom:"+callsignFrom);

        if (i3 == 0 && n3 == 0) {//free text
            if (extraInfo.length() < 13) {
                return String.format("%-13s", extraInfo.toUpperCase());
            } else {
                return extraInfo.toUpperCase().substring(0, 13);
            }
        }
        if (i3 == 0 && (n3 == 3 || n3 == 4)) {//Field Day
            return String.format("%s %s %s%d%s %s"
                    ,callsignTo
                    ,callsignFrom
                    ,r_flag==0?"":"R "
                    ,eu_serial
                    ,arrl_class
                    ,arrl_rac
            );
        }

        if (i3 == 0 && (n3 == 1)) {//DXpedition

            return String.format("%s RR73; %s %s %s%d"
                    ,callsignTo
                    ,dx_call_to2
                    ,hashList.getCallsign(new long[]{callFromHash10})
                    ,report > 0 ? "+" : "-"
                    ,report
            );
        }

        if (i3 == 3){//RTTY RU message
            return String.format("%s%s %s %s%d %s"
                    ,rtty_tu==0?"":"TU; "
                    ,callsignTo
                    ,callsignFrom
                    ,r_flag==0?"":"R "
                    ,report
                    ,rtty_state);
        }

        if (i3 == 5){//EU VHF <G4ABC> <PA9XYZ> R 570007 JO22DB
            return String.format("%s %s %s%d%04d %s"
                    , callsignTo
                    , callsignFrom
                    , r_flag == 0?"":"R "
                    , report
                    , eu_serial
                    , maidenGrid
                    ).trim();
        }

        if (modifier != null && checkIsCQ()) {//modifier
            if (modifier.matches("[0-9]{3}|[A-Z]{1,4}")) {
                return String.format("%s %s %s %s", callsignTo, modifier, callsignFrom, extraInfo).trim();
            }
        }
        return String.format("%s %s %s", callsignTo, callsignFrom, extraInfo).trim();
    }


    /**
     * Time offset (DT) of the message. May be inaccurate; revisit once the decoder is understood
     *
     * @return String as a string for display
     */
    @SuppressLint("DefaultLocale")
    public String getDt() {
        return String.format("%.1f", time_sec);
    }

    /**
     * SNR of the decoded message in dB (calculation not finalized; 000 used as placeholder)
     *
     * @return String as a string for display
     */
    public String getdB() {
        return String.valueOf(snr);
    }
	
	public String getmaidenGrid() {
		return String.valueOf(maidenGrid);
    }

    /**
     * Whether the message is in an odd or even slot.
     *
     * @return boolean true for even slots (seconds 0 and 30)
     */
    public boolean isEvenSequence() {
        if (signalFormat == FT8Common.FT8_MODE) {
            return (utcTime / 1000) % 15 == 0;
        } else {
            return (utcTime / 100) % 75 == 0;
        }
    }

    /**
     * Which time slot the message is in.
     *
     * @return String time modulo the slot period
     */
    public int getSequence() {
        return Math.floorMod(getSlotIndex(), 2);
    }

    public int getSequence4() {
        return Math.floorMod(getSlotIndex(), 4);
    }

    public long getSlotStartUtc() {
        return getSlotIndex() * getSlotDurationMillis();
    }

    private long getSlotIndex() {
        // Keep the receiver's tolerance for timestamps just before the slot boundary.
        return Math.floorDiv(utcTime + (signalFormat == FT8Common.FT8_MODE ? 750 : 370),
                getSlotDurationMillis());
    }

    private int getSlotDurationMillis() {
        return signalFormat == FT8Common.FT8_MODE
                ? FT8Common.FT8_SLOT_TIME_MILLISECOND : FT8Common.FT4_SLOT_TIME_MILLISECOND;
    }

    /**
     * Message contains my callsign
     *
     * @return boolean
     */
    public boolean inMyCall() {
        //check for my call; if mine has /P or /R, the other side may drop the suffix
//        if (GeneralVariables.myCallsign.length() == 0) return false;

         return GeneralVariables.checkIsMyCallsign(this.callsignFrom)
                 ||GeneralVariables.checkIsMyCallsign(this.callsignTo);
//        return this.callsignFrom.contains(GeneralVariables.myCallsign)
//                || this.callsignTo.contains(GeneralVariables.myCallsign);
    }
/*
i3.n3 type	Purpose	Example	Bit fields
0.0	Free Text	TNX BOB 73 GL	f71
0.1	DXpedition	K1ABC RR73; W9XYZ <KH1/KH7Z> -08	c28 c28 h10 r5
0.3	Field Day	K1ABC W9XYZ 6A WI	c28 c28 R1 n4 k3 S7
0.4	Field Day	W9XYZ K1ABC R 17B EMA	c28 c28 R1 n4 k3 S7
0.5	Telemetry	123456789ABCDEF012	t71
1.	Std Msg	K1ABC/R W9XYZ/R R EN37	c28 r1 c28 r1 R1 g15
2.	EU VHF	G4ABC/P PA9XYZ JO22	c28 p1 c28 p1 R1 g15
3.	RTTY RU	K1ABC W9XYZ 579 WI	t1 c28 c28 R1 r3 s13
4.	NonStd Call	<W9XYZ> PJ4/K1ABC RRR	h12 c58 h1 r2 c1
5.	EU VHF	<G4ABC> <PA9XYZ> R 570007 JO22DB	h12 h22 R1 r3 s11 g25
*/
/*
Tag	Meaning
c1	first callsign is CQ; h12 ignored
c28	standard callsign, CQ, DE, QRZ or 22-bit hash
c58	non-standard callsign, up to 11 chars
f71	free text, up to 13 chars
g15	4-char grid, report, RRR, RR73, 73 or blank
g25	6-char grid
h1	hashed callsign is the second callsign
h10	hashed callsign, 10 bits
h12	hashed callsign, 12 bits
h22	hashed callsign, 22 bits
k3	Field Day class: A, B, ... F
n4	number of transmitters: 1-16, 17-32
p1	callsign suffix /P
r1	callsign suffix /R
r2	RRR, RR73, 73 or blank
r3	report: 2-9, shown as 529-599 or 52-59
R1	R
r5	report: -30 to +30, even only
s11	serial number (0-2047)
s13	serial number (0-7999) or state/province
S7	ARRL/RAC section
t1	TU;
t71	telemetry, up to 18 hex digits

*/


    /**
     * Sender's callsign. TODO: the proper fromTo fix belongs in decode.c
     * Message types with a sender callsign: i1, i2, i3, i4, i5, i0.1, i0.3, i0.4
     *
     * @return String the callsign
     */
    public String getCallsignFrom() {
        if (callsignFrom == null) {
            return "";
        }
        return callsignFrom.replace("<", "").replace(">", "");
    }

    /**
     * Receiving callsign of the QSO message
     *
     * @return
     */
    public String getCallsignTo() {
        if (callsignTo == null) {
            return "";
        }
        if (callsignTo.length() < 2) {
            return "";
        }
        if (callsignTo.substring(0, 2).equals("CQ") || callsignTo.substring(0, 2).equals("DE")
                || callsignTo.substring(0, 3).equals("QRZ")) {
            return "";
        }
        return callsignTo.replace("<", "").replace(">", "");
    }

    /**
     * Maidenhead grid from the message
     *
     * @return String, Maidenhead grid, or "" if none.
     */
    public String getMaidenheadGrid(DatabaseOpr db) {
        if (i3 != 1 && i3 != 2) {//only i3=1 (standard) or i3=2 (VHF) messages carry a grid
            return GeneralVariables.getGridByCallsign(callsignFrom, db);//look up the grid in the table
        } else {
            String[] msg = getMessageText().split(" ");
            if (msg.length < 1) {
                return GeneralVariables.getGridByCallsign(callsignFrom, db);//look up the grid in the table
            }
            String s = msg[msg.length - 1];
            if (MaidenheadGrid.checkMaidenhead(s)) {
                return s;
            } else {//not a grid, probably a signal report
                return GeneralVariables.getGridByCallsign(callsignFrom, db);//look up the grid in the table
            }
        }
    }


	// get modifier
    public String getModifier() {		
        if (signalFormat == FT8Common.FT8_MODE) {
			if (modifier != null) {
				return modifier.replace("<", "").replace(">", "");
			}
		}
		return "format:"+signalFormat+" "+modifier;
    }



    public String getToMaidenheadGrid(DatabaseOpr db) {
        if (checkIsCQ()) return "";
        return GeneralVariables.getGridByCallsign(callsignTo, db);
    }

    /**
     * Whether the message is a CQ
     *
     * @return boolean true if CQ
     */
    public boolean checkIsCQ() {
        String s = callsignTo.trim().split(" ")[0];
		//Log.d(TAG,"CheckIsCQ:"+s);
        if (s == null) {
            return false;
        } else {
            return (s.equals("CQ") || s.equals("DE") || s.equals("QRZ"));
        }
    }

    /**
     * Message type, i3.n3.
     *
     * @return message type
     */

    public String getCommandInfo() {
        return getCommandInfoByI3N3(i3, n3);
    }

    /**
     * Message type, i3.n3.
     *
     * @param i i3
     * @param n n3
     * @return message type
     */
    @SuppressLint("DefaultLocale")
    public static String getCommandInfoByI3N3(int i, int n) {
        String format = "%d.%d:%s";
        switch (i) {
            case 1:
            case 2:
                return String.format(format, i, 0, GeneralVariables.getStringFromResource(R.string.std_msg)); //standard message
            case 5:
                return String.format(format, i, 0, "EU VHF");
            case 3:
                return String.format(format, i, 0, GeneralVariables.getStringFromResource(R.string.rtty_ru_msg)); //RTTY RU
            case 4:
                return String.format(format, i, 0, GeneralVariables.getStringFromResource(R.string.none_std_msg)); //non-standard message
            case 0:
                switch (n) {
                    case 0:
                        return String.format(format, i, n, GeneralVariables.getStringFromResource(R.string.free_text)); //free text
                    case 1:
                        return String.format(format, i, n, GeneralVariables.getStringFromResource(R.string.dXpedition)); //DXpedition
                    case 3:
                    case 4:
                        return String.format(format, i, n, GeneralVariables.getStringFromResource(R.string.field_day)); //Field Day
                    case 5:
                        return String.format(format, i, n, GeneralVariables.getStringFromResource(R.string.telemetry)); //telemetry
                }
        }
        return "";
    }

    //transmit target for the sender
    public TransmitCallsign getFromCallTransmitCallsign() {
        return new TransmitCallsign(this.i3, this.n3, this.callsignFrom, freq_hz
                , this.getSequence()
                , snr);
    }

    //transmit target for the called station. NOTE: its slot is the opposite of the sender's!
    public TransmitCallsign getToCallTransmitCallsign() {
        if (report == -100) {//no report in the message: use the sender's SNR
            return new TransmitCallsign(this.i3, this.n3, this.callsignTo, freq_hz, (this.getSequence() + 1) % 2, snr);
        } else {
            return new TransmitCallsign(this.i3, this.n3, this.callsignTo, freq_hz, (this.getSequence() + 1) % 2, report);
        }
    }

    @SuppressLint("DefaultLocale")
    public String toHtml() {
        StringBuilder result = new StringBuilder();

        result.append("<td class=\"default\" >");
        result.append(UtcTimer.getDatetimeStr(utcTime));
        result.append("</td>\n");

        result.append("<td class=\"default\" >");
        result.append(getdB());
        result.append("</td>\n");

        result.append("<td class=\"default\" >");
        result.append(String.format("%.1f", time_sec));
        result.append("</td>\n");

        result.append("<td class=\"default\" >");
        result.append(String.format("%.0f", freq_hz));
        result.append("</td>\n");

        result.append("<td class=\"default\" >");
        result.append(getMessageText());
        result.append("</td>\n");

        result.append("<td class=\"default\" >");
        result.append(BaseRigOperation.getFrequencyStr(band));
        result.append("</td>\n");

        return result.toString();
    }
	
	
	// BV6LC
	public int getI3() {
        return i3;
    }
	public int getN3() {
        return n3;
    }

	
	
	
}
