package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;
/**
 * Shared globals. mainContext is a potential memory leak, to be fixed later.
 * mainContext
 * 2025/7/1 added uptime logging
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.Log;

import androidx.lifecycle.MutableLiveData;
import androidx.appcompat.app.AppCompatDelegate;

import radio.yl3ask.ft8yl.callsign.CallsignDatabase;
import radio.yl3ask.ft8yl.callsign.CallsignInfo; //BV6LC
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.ft8transmit.QslRecordList;
import radio.yl3ask.ft8yl.html.HtmlContext;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;

import radio.yl3ask.ft8yl.wave.HamRecorder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Date;
import java.util.TimeZone;

import java.io.IOException;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.OutputStreamWriter;
import java.io.BufferedWriter;

import java.io.FileWriter;
import java.io.InputStreamReader;

import java.net.NetworkInterface; //BV6LC
import java.net.SocketException;  //BV6LC
import java.util.Enumeration;     //BV6LC
import java.net.InetAddress;      //BV6LC
import java.net.Inet4Address;     //BV6LC

import radio.yl3ask.ft8yl.LogExt;


import android.os.Handler;
import android.os.Looper;




public class GeneralVariables {
    private static final String TAG = "GeneralVariables";
    /** How the app names itself to other software: PSKReporter, HTTP User-Agent, ADIF. */
    public static final String APP_NAME = "FT8YL";
    public static String VERSION = BuildConfig.VERSION_NAME;
    /** ADIF file header naming this app (PROGRAMID / PROGRAMVERSION). */
    public static String adifHeader() {
        return APP_NAME + " ADIF Export\n<PROGRAMID:" + APP_NAME.length() + ">" + APP_NAME
                + "\n<PROGRAMVERSION:" + VERSION.length() + ">" + VERSION + "\n<eoh>\n";
    }
    public static String BUILD_DATE = BuildConfig.apkBuildTime; // build time
    public static int MESSAGE_COUNT = 3000; // maximum number of cached messages
    public static boolean saveSWLMessage=false; // save decoded messages
    public static boolean saveSWL_QSO=false;//save QSOs found in decoded messages
	public static boolean enableWavelog=false; // upload each logged QSO to Wavelog
	public static boolean enableQRZ=false;//enable QRZ auto sync
	public static int qrzUploadOpt=0; // QRZ bulk upload period
	public static int wavelogUploadOpt=0; // Wavelog bulk upload period
	
	public static boolean enablePskSpot=true;//upload to PSK Reporter (on by default, BV6LC)
	public static boolean enablePskSpotChange=false;//PSK Reporter upload setting changed
	public static String antenna="";// antenna model for PSK Reporter
	public static int gpsPrecision=1; //0:low 1:medinu 2:high 3:Ultra High
	
	public static boolean enableswrAlcAlert=true;//SWR/ALC alerts
	
	public static boolean forceOnce=false; // user override: ignore received info and force transmit
	
	public static String sotamat="";// SOTAmat info
	public static String rigName ="";// rig name
	
	
    //public static boolean deepDecodeMode=false;//deep decode enabled
	public static int deepDecodeMode=1;//decode depth (0 fast, 1 balanced, 2 deep)

    public static boolean audioOutput32Bit =true;//audio output type: true=float, false=int16
    public static int audioSampleRate=12000;//TX audio sample rate
	
	public static boolean isFT4 = false; //FT4 mode
	
	public static int darkModeSetting = 2;  // 0=follow system, 1=light, 2=dark
	//observe dark mode
	public static final MutableLiveData<Integer> mutableDarkModeSetting = new MutableLiveData<>();
	
	
	public static HamRecorder hamRecorder; 
	
	public static MutableLiveData<Boolean> mutableIsFT4 = new MutableLiveData<>(false); // observe isFT4
	
	public static void setIsFT4(boolean value) {
	   isFT4 = value;
	   new Handler(Looper.getMainLooper()).post(() -> {
			   mutableIsFT4.setValue(value);
	   });
	   //GeneralVariables.ft8TransmitSignal.restartUtcTimer();
    }
	
	
	
	
	
	

    public static MutableLiveData<Float> mutableVolumePercent = new MutableLiveData<>();
    public static float volumePercent = 0.8f;//playback volume as a fraction //default changed from 0.5f to 0.8f
	
	public static MutableLiveData<Float> mutableSwr = new MutableLiveData<>(); // SWR value
	
	public static Float Swr=0f;   // SWR while transmitting
	//public static Float Power=0f; // power while transmitting
	public static final MutableLiveData<Float> mutablePower = new MutableLiveData<>(0f);
	

    public static int flexMaxRfPower=10;//Flex max RF power
    public static int flexMaxTunePower=10;//Flex max tune power

    private Context mainContext;
    public static CallsignDatabase callsignDatabase = null;

    public void setMainContext(Context context) {
        mainContext = context;
    }

    //public static double maxDist = 0;//max distance

    //worked zone lists
    public static final Map<String, String> dxccMap = new HashMap<>();
    public static final Map<Integer, Integer> cqMap = new HashMap<>();
    public static final Map<Integer, Integer> ituMap = new HashMap<>();

    private static final Map<String, Integer> excludedCallsigns = new HashMap<>();
	
	
	private static final String LOG_FILE_NAME = "ft8tw_log.txt";
	private static long programStartTimeMillis = 0; // start time
	private static String startTimeStr;             // start time string
	public  static boolean timeSynced=false;             // time sync already done
	
	private static final SimpleDateFormat  fullTimeFormatter_yymmddhhmmss = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
	static {
		fullTimeFormatter_yymmddhhmmss.setTimeZone(TimeZone.getDefault()); // phone's current timezone
	}
	
	private static BufferedWriter logWriter = null; // file handle for writing
	
	private static final long MIN_LOG_INTERVAL_MS = 3000; // minimum log interval: 3 s
	private static final Map<String, Long> throttledLogMap = new HashMap<>();
	
	public static SseServer sseServer;// SSE server instance
	public static FT8TransmitSignal ft8TransmitSignal = null;
	
	public static int qsoCnt=0; //worked-before count
	
	public static int qsoFilterOpt=0;
	//public static int qsoFilterMode=0; //worked-before filter, 0: forever 1: last Value days 2: last Value hours
	//public static int qsoFilterValue=0; //worked-before filter value
	
	
	/*
	// messages for the monitor
	// message record class
    public static class MonitorMessageRecord {
        private long timestamp;
        private String message;
        
        public MonitorMessageRecord(long timestamp, String message) {
            this.timestamp = timestamp;
            this.message = message;
        }
        
        public long getTimestamp() {
            return timestamp;
        }
        
        public String getMessage() {
            return message;
        }
        
        @Override
        public String toString() {
            return "MessageRecord{timestamp=" + timestamp + ", message='" + message + "'}";
        }
    }
	
	// message list
    private static List<MonitorMessageRecord> monitorMessageQueue = new ArrayList<>();
	
	/**
     * Add a message to the list (with the current timestamp)
     * @param message message to add
     */
	/* 
    public static void addMonitorMessage(String message) {
        long currentTimestamp = System.currentTimeMillis();
        MonitorMessageRecord record = new MonitorMessageRecord(currentTimestamp, message);
        monitorMessageQueue.add(record);
    }
	*/
	/**
     * Take the oldest record (FIFO)
     * @return the oldest MessageRecord, or null if empty
     */
	 
	/* 
    public static MonitorMessageRecord getEarliestMessage() {
        if (monitorMessageQueue.isEmpty()) {
            return null;
        }
        // remove and return the first (oldest) record
        return monitorMessageQueue.remove(0);
    }
	*/
	
	private static final SimpleDateFormat timeFormatter = new SimpleDateFormat("HH:mm:ss", Locale.US);
	static {
		timeFormatter.setTimeZone(TimeZone.getDefault()); // phone's current timezone
	}
	
	
	
	//public static boolean hasShownUsbSelectDialog = false; //USB device already chosen

    /**
     * Add excluded prefixes
     *
     * @param callsigns callsigns
     */
    public static synchronized void addExcludedCallsigns(String callsigns) {
        excludedCallsigns.clear();
        String[] s = callsigns.toUpperCase().replace(" ", ",")
                .replace("|", ",")
                .replace("，", ",").split(",");
        for (int i = 0; i < s.length; i++) {
            if (s[i].length() > 0) {
                excludedCallsigns.put(s[i], 0);
            }
        }
    }

    /**
     * Whether the callsign has an excluded prefix
     *
     * @param callsign callsign
     * @return true if excluded
     */
    public static synchronized boolean checkIsExcludeCallsign(String callsign) {
		LogExt.d(TAG , "check Is Exclude Call sign:"+ callsign);
        Iterator<String> iterator = excludedCallsigns.keySet().iterator();
        while (iterator.hasNext()) {
            String key = iterator.next();
            if (callsign.toUpperCase().indexOf(key) == 0) {
				LogExt.d(TAG , "Excluded!!"+ key);
                return true;
            }
        }
        return false;
    }

    /**
     * Excluded callsign prefixes
     *
     * @return the list
     */
    public static synchronized String getExcludeCallsigns() {
        StringBuilder calls = new StringBuilder();
        Iterator<String> iterator = excludedCallsigns.keySet().iterator();
        int i = 0;
        while (iterator.hasNext()) {
            String key = iterator.next();
            if (i == 0) {
                calls.append(key);
            } else {
                calls.append(",").append(key);
            }
            i++;
        }
        return calls.toString();
    }


    //QSO records, successful and not
    public static QslRecordList qslRecordList = new QslRecordList();

    //leak warning suppressed: the Application Context shouldn't leak
    @SuppressLint("StaticFieldLeak")
    private static GeneralVariables generalVariables = null;

    public static GeneralVariables getInstance() {
        if (generalVariables == null) {
            generalVariables = new GeneralVariables();
        }
        return generalVariables;
    }

    public static Context getMainContext() {
        return GeneralVariables.getInstance().mainContext;
    }


    public static int QUERY_FREQ_TIMEOUT = 2000;//frequency polling interval, 2 s
    public static int START_QUERY_FREQ_DELAY = 2000;//delay before frequency polling starts

    public static final int DEFAULT_LAUNCH_SUPERVISION = 15 * 60 * 1000;//default TX supervision, 15 min (the options have 15 min but no 10 min)
    private static String myMaidenheadGrid = "";
    public static MutableLiveData<String> mutableMyMaidenheadGrid = new MutableLiveData<>();

    public static int connectMode = ConnectMode.USB_CABLE;//connection: USB==0, BLUE_TOOTH==1
	public static MutableLiveData<Integer> mutableconnectMode = new MutableLiveData<>();

	

	
	public static String btName = "";		// Bluetooth device MAC BV6LC
	public static boolean btListen = false;	// Bluetooth listening  BV6LC

    //public static String bluetoothDeviceAddress=null;//Bluetooth device address to connect to


    //callsign-to-grid map. TODO: move this into the background tracking info too
    //public static ArrayList<CallsignMaidenheadGrid> callsignMaidenheadGrids=new ArrayList<>();
    public static final Map<String, String> callsignAndGrids = new ConcurrentHashMap<>();
    //private static final Map<String,String> callsignAndGrids=new HashMap<>();

    public static String myCallsign = "";//my callsign
    public static String toModifier = ""; // CQ modifier
    private static float baseFrequency = 1000; // audio frequency
	
	public static String targetCallsign = ""; // callsign about to be called
	public static int targetCallsignsnr = -33; // SNR of the callsign about to be called

    public static boolean simpleCallItemMode=false; // compact message list
    public static boolean vibrateOn73 = true; // short vibration when a station sends us RR73/73
    public static boolean useMiles = false; // distance unit; kilometres unless chosen in Settings

    public static MutableLiveData<Float> mutableBaseFrequency = new MutableLiveData<>();
	public static String wavelogUrl = ""; // Wavelog server URL
	public static String wavelogApiKey = ""; // Wavelog API key (stored encrypted)
	public static String wavelogStationId = ""; // Wavelog station profile ID
	
	public static String qrzApiKey = ""; //QRZ API key
	public static volatile String webPin = ""; // Password for the web log server, made once and kept in config

    public static boolean synFrequency = false;//transmit on the same frequency
    public static int transmitDelay = 500;//TX delay; also the decode time left for the previous slot
    public static int pttDelay = 100;//PTT response time: rigs take a moment to respond to PTT; default 100 ms
    public static int civAddress = 0xa4;//CI-V address
    public static int baudRate = 19200;//baud rate
    public static final java.util.concurrent.atomic.AtomicLong receiveContext = new java.util.concurrent.atomic.AtomicLong();
    public static volatile boolean phoneMode;
    public static volatile ReceiveSpectrum receiveSpectrum = ReceiveSpectrum.AUDIO;
    public static volatile long band = 14074000;//carrier frequency
    public static int serialDataBits=8;//default 8
    public static int serialParity = 0;//UsbSerialPort.PARITY_NONE, default 0 (none)
    public static int serialStopBits=1;//stop bits mapping: 1=1, 2=3, 3=1.5
    public static int instructionSet = 0;//instruction set: 0 ICOM, 1 Yaesu gen 2, 2 Yaesu gen 3
    public static int bandListIndex = -1;//band index
    public static MutableLiveData<Integer> mutableBandChange = new MutableLiveData<>();//band index changes
    public static int controlMode = ControlMode.VOX;
    public static int modelNo = 0;
    public static int launchSupervision = DEFAULT_LAUNCH_SUPERVISION;//TX supervision
    private static volatile long launchSupervisionStart = android.os.SystemClock.elapsedRealtime();// Last user interaction, including time spent asleep.
    public static int noReplyLimit = 0;//max unanswered calls, 0 = ignore

    public static int noReplyCount = 0;//unanswered call count

    //the 4 fields below are for ICOM network connections
    public static String icomIp = "255.255.255.255";
    public static int icomUdpPort = 50001;
    public static String icomUserName = "ic705";
    public static String icomPassword = "";


    public static boolean autoFollowCQ = false;//auto-follow CQ (autoCallFollow)
    //public static boolean autoAddFollow = true;//auto-call followed callsigns (CQ order)
	
	public static int autoFollowCQOrder = 0;//auto CQ order
	
    public static ArrayList<String> QSL_Callsign_list = new ArrayList<>();//callsigns with a successful QSL
    public static ArrayList<String> QSL_Callsign_list_other_band = new ArrayList<>();//callsigns QSLed on other bands

    // FailCallSign list
    public static List<String> failCallSignList = new ArrayList<>();
	// call candidate list
    //public static List<String> candidateCallSignList = new ArrayList<>();
	public static List<Map<String, Object>> candidateCallSignList_CQME = new ArrayList<>(); // candidate list


    public static final ArrayList<String> followCallsign = new ArrayList<>();//followed callsigns

    public static ArrayList<Ft8Message> transmitMessages = new ArrayList<>();//followed list shown on the call screen
	
	

    public static void setMyMaidenheadGrid(String grid) {
        myMaidenheadGrid = grid;
        mutableMyMaidenheadGrid.postValue(grid);
    }

    public static String getMyMaidenheadGrid() {
        return myMaidenheadGrid;
    }
	
	public static String getMyMaidenheadGrid(int length) {
		String grid;
		grid=myMaidenheadGrid;
		
		grid = grid.substring(0, 
							  Math.min( length,
										grid.length()
									   )
							);
									
        return grid;
    }

    public static float getBaseFrequency() {
        return baseFrequency;
    }

    public static void setBaseFrequency(float baseFrequency) {
        mutableBaseFrequency.postValue(baseFrequency);
        GeneralVariables.baseFrequency = baseFrequency;
    }
	
	public static void setSwl(float swl) {
        mutableSwr.postValue(swl);
        GeneralVariables.Swr = swl;
    }
	

	
	
	public static void setConnetMode(Integer mode){
		mutableconnectMode.postValue(connectMode); // set the initial value
		GeneralVariables.connectMode=mode;
	}

	public static String getWavelogUrl() {
		 return wavelogUrl;
	}
	public static String getWavelogStationId() {
		return wavelogStationId;
	}
	public static String getWavelogApiKey() {
		return wavelogApiKey;
	}
	public static String getQrzApiKey() {
		return qrzApiKey;
	}
	

    @SuppressLint("DefaultLocale")
    public static String getBaseFrequencyStr() {
        return String.format("%.0f", baseFrequency);
    }

    public static String getCivAddressStr() {
        return String.format("%2X", civAddress);
    }

    public static String getTransmitDelayStr() {
        return String.valueOf(transmitDelay);
    }

    public static String getBandString() {
        return BaseRigOperation.getFrequencyAllInfo(band);
    }

    /**
     * Whether the callsign has been worked
     *
     * @param callsign callsign
     * @return true if found
     */
    public static synchronized boolean checkQSLCallsign(String callsign) {
        return QSL_Callsign_list.contains(callsign);
    }

    /**
     * Whether the callsign has been worked on another band
     *
     * @param callsign callsign
     * @return true if found
     */
    public static boolean checkQSLCallsign_OtherBand(String callsign) {
        return QSL_Callsign_list_other_band.contains(callsign);
    }

    /**
     * Whether the callsign matches mine
     * @param callsign callsign
     * @return boolean
     */
    static public boolean checkIsMyCallsign(String callsign){
        if ( GeneralVariables.myCallsign == null || GeneralVariables.myCallsign.length() == 0 || callsign==null || callsign.trim().length() == 0) return false;
        //String temp = getShortCallsign(GeneralVariables.myCallsign);
        //return callsign.contains(temp);
		//2025/11/28 fixed messages not addressed to me matching too
		String myCall = GeneralVariables.myCallsign.trim().toUpperCase();
		String msgCall = callsign.trim().toUpperCase();
    
		return msgCall.equals(myCall) // BV6LC → BV6LC ✅
			|| msgCall.startsWith(myCall + "/") //BV6LC/P → ✅
			|| msgCall.endsWith("/" + myCall); //HB9/BV6LC → ✅
		
		
    }

    /**
     * For compound callsigns, strip the prefix or suffix
     * @return callsign
     */
    static public String getShortCallsign(String callsign){
        if (callsign.contains("/")){
            String[] temp = callsign.split("/");
            int max =0;
            int max_index =0;
            for (int i = 0; i < temp.length; i++) {
                if (temp[i].length()>max){
                    max = temp[i].length();
                    max_index=i;
                }
            }
            return temp[max_index];
        }else{
            return callsign;
        }
    }

    /**
     * Whether the callsign is in the followed list
     *
     * @param callsign callsign
     * @return true if found
     */
    public static boolean callsignInFollow(String callsign) {
        synchronized (followCallsign) { return followCallsign.contains(callsign); }
    }

    /**
     * Add to the worked callsign list
     *
     * @param callsign callsign
     */
    public static synchronized void addQSLCallsign(String callsign) {
        if (!checkQSLCallsign(callsign)) {
            QSL_Callsign_list.add(callsign);
        }
    }

    public static String getMyMaidenhead4Grid() {
        if (myMaidenheadGrid!=null && myMaidenheadGrid.length() > 4) {
            return myMaidenheadGrid.substring(0, 4);
        }
        return myMaidenheadGrid;
    }

    public static String getMyGrid(){
		if (myMaidenheadGrid!=null && myMaidenheadGrid.length() > 4) {
			return myMaidenheadGrid.substring(0, 4);
		}
		return myMaidenheadGrid;
    }
	
	public static String getMyGridBySetting(){
		String grid;
		grid=myMaidenheadGrid;
		
		grid=grid.substring(0, Math.min( (GeneralVariables.gpsPrecision*2+4),
																				grid.length() )
														);
		
        return grid;
    }

    /**
     * Reset the automation start time
     */
    public static void resetLaunchSupervision() {
        launchSupervisionStart = android.os.SystemClock.elapsedRealtime();
    }

    /**
     * How long the automation has been running
     *
     * @return ms
     */
    public static int launchSupervisionCount() {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L,
                android.os.SystemClock.elapsedRealtime() - launchSupervisionStart));
    }

    public static boolean isLaunchSupervisionTimeout() {
        if (launchSupervision == 0) return false;//0 = no supervision
        return launchSupervisionCount() > launchSupervision;
    }

    /**
     * Message sequence number from extraInfo
     *
     * @param extraInfo the message's extra info
     * @return sequence number
     */
    public static int checkFunOrderByExtraInfo(String extraInfo) {
        if (checkFun5(extraInfo)) return 5; //73 
        if (checkFun4(extraInfo)) return 4; // RR73 RRR
        if (checkFun3(extraInfo)) return 3;  // R?
        if (checkFun2(extraInfo)) return 2;  // -10
        if (checkFun1(extraInfo)) return 1;  // PLXX
        return -1;
    }

    /**
     * Message sequence number, or -1 if it can't be parsed
     *
     * @param message message
     * @return sequence number
     */
    public static int checkFunOrder(Ft8Message message) {
        if (message.checkIsCQ()) {
			//Log.d(TAG,"  CheckFunOrder--- message.checkIsCQ()---");
			return 6;
		}
		//Log.d(TAG,"  CheckFunOrder--- extraInfo---:"+message.extraInfo);
        return checkFunOrderByExtraInfo(message.extraInfo);

    }


    //is a grid report
    public static boolean checkFun1(String extraInfo) {
        //grid must be 4 chars, or absent
        return (extraInfo.trim().matches("[A-Z][A-Z][0-9][0-9]") && !extraInfo.equals("RR73"))
                || (extraInfo.trim().length() == 0);

    }

    //is a signal report, e.g. -10
	public static boolean checkFun2(String extraInfo) {
		if (extraInfo == null || extraInfo.trim().length() < 2) {
			//Log.d(TAG, "Check 2 <2!!!---");
			return false; // shorter than 2 chars
		}

		try {
			int value = Integer.parseInt(extraInfo.trim()); // parse as integer
			//Log.d(TAG, "Check 2 value---:" + value);

			// check the range
			return (value >= -99 && value <= -1) || (value >= 0 && value <= 72);
		} catch (NumberFormatException e) {
			//Log.d(TAG, "Check 2 parse failed---" + e.getMessage());
			return false; // invalid number
		}
	}


    //is an R signal report, e.g. R-10
	public static boolean checkFun3(String extraInfo) {
		// null or too short
		if (extraInfo == null || extraInfo.trim().length() < 2) {
			return false;
		}

		// trim
		String trimmed = extraInfo.trim();

		// first or second char must be 'R'
		if (!(trimmed.charAt(0) == 'R' || (trimmed.length() > 1 && trimmed.charAt(1) == 'R'))) {
			return false;
		}

		// numeric part
		String numberPart = trimmed.replaceFirst("R", "").trim();

		try {
			// parse the number
			int number = Integer.parseInt(numberPart);

			// no sign: range 0 to 72
			if (number >= 0 && number <= 72) {
				return true;
			}

			// negative: range -1 to -99
			if (number >= -99 && number <= -1) {
				return true;
			}

		} catch (NumberFormatException e) {
			// invalid number
			return false;
		}

		// otherwise false
		return false;
	}
    //is RRR or RR73
    public static boolean checkFun4(String extraInfo) {
        return extraInfo.trim().equals("RR73") || extraInfo.trim().equals("RRR");
    }

    //is 73
    public static boolean checkFun5(String extraInfo) {
        return extraInfo.trim().equals("73");
    }


    /**
     * Parse a signal report into report
     * @param extraInfo extra info
     * @return report value, or -100 if none
     */
    public static int checkFun2_3(String extraInfo){
        if (extraInfo.equals("73")) return -100;
        if (extraInfo.matches("[R]?[+-]?[0-9]{1,2}")){
            try {
                return Integer.parseInt(extraInfo.replace("R",""));
            } catch (Exception e) {
                return -100;
            }
        }
        return -100;
    }

    /**
     * Parse a grid report into report
     * @param extraInfo extra info
     * @return signal report
     */
    public static boolean checkFun1_6(String extraInfo){
        return  extraInfo.trim().matches("[A-Z][A-Z][0-9][0-9]")
                && !extraInfo.trim().equals("RR73");
    }
    /**
     * Whether the QSO ends here: RRR, RR73, 73
     * @param extraInfo extra info
     * @return true if so
     */
    public static boolean checkFun4_5(String extraInfo){
        return extraInfo.trim().equals("RR73")
                || extraInfo.trim().equals("RRR")
                ||extraInfo.trim().equals("73");
    }

    /**
     * Get a string from strings.xml
     *
     * @param id id
     * @return the string
     */
    public static String getStringFromResource(int id) {
        if (getMainContext() != null) {
            return getMainContext().getString(id);
        } else {
            return "";
        }
    }


    /**
     * Add a worked DXCC entity to the set
     *
     * @param dxccPrefix DXCC prefix
     */
    public static void addDxcc(String dxccPrefix) {
        dxccMap.put(dxccPrefix, dxccPrefix);
    }

    /**
     * Whether the DXCC entity has been worked
     *
     * @param dxccPrefix DXCC prefix
     * @return true if worked
     */
    public static boolean getDxccByPrefix(String dxccPrefix) {
        return dxccMap.containsKey(dxccPrefix);
    }

    /**
     * Add a CQ zone to the list
     *
     * @param cqZone CQ zone number
     */
    public static void addCqZone(int cqZone) {
        cqMap.put(cqZone, cqZone);
    }

    /**
     * Whether the CQ zone has been worked
     *
     * @param cq CQ zone number
     * @return true if worked
     */
    public static boolean getCqZoneById(int cq) {
        return cqMap.containsKey(cq);
    }

    /**
     * Add an ITU zone to the worked list
     *
     * @param itu ITU zone number
     */
    public static void addItuZone(int itu) {
        ituMap.put(itu, itu);
    }

    /**
     * Whether the ITU zone has been worked
     *
     * @param itu ITU zone number
     * @return true if worked
     */
    public static boolean getItuZoneById(int itu) {
        return ituMap.containsKey(itu);
    }

    //fires on new grids
    public static MutableLiveData<String> mutableNewGrid = new MutableLiveData<>();

    /**
     * Add a callsign-to-grid mapping to the callsign-grid table
     *
     * @param callsign callsign
     * @param grid     grid
     */
    public static void addCallsignAndGrid(String callsign, String grid) {
        if (grid.length() >= 4) {
            callsignAndGrids.put(callsign, grid);
            mutableNewGrid.postValue(grid);
        }
    }

    /**
     * Callsign-grid table: look up the grid by callsign.
     * If not in memory, check the database.
     *
     * @param callsign callsign
     * @return true if a grid exists
     */
    public static boolean getCallsignHasGrid(String callsign) {
        return callsignAndGrids.containsKey(callsign);
    }

    /**
     * Callsign-grid table: true only if both callsign and grid match.
     * Used to decide whether to update the table in the database
     *
     * @param callsign callsign
     * @param grid     grid
     * @return true if the mapping matches
     */
    public static boolean getCallsignHasGrid(String callsign, String grid) {
        if (!callsignAndGrids.containsKey(callsign)) return false;//callsign not present at all
        String s = callsignAndGrids.get(callsign);
        if (s == null) return false;
        return s.equals(grid);
    }

    public static String getGridByCallsign(String callsign, DatabaseOpr db) {
        String s = callsign.replace("<", "").replace(">", "");
        if (getCallsignHasGrid(s)) {
            return callsignAndGrids.get(s);
        } else {
            db.getCallsignQTH(callsign);
            return "";
        }
    }
    public static String getCountryByCallsign(String callsign) { // BV6LC
        String s = callsign.replace("<", "").replace(">", "");
        CallsignInfo callsignInfo = callsignDatabase.getCallInfo(s);
        if (callsignInfo == null || callsignInfo.CountryNameEn == null) return "";
        return callsignInfo.CountryNameEn;
    }

    /**
     * Render the callsign-grid table as HTML
     *
     * @return HTML
     */
    public static String getCallsignAndGridToHTML() {
        StringBuilder result = new StringBuilder();
        int order = 0;
        for (String key : callsignAndGrids.keySet()) {
            order++;
            HtmlContext.tableKeyRow(result,order % 2 != 0,key,callsignAndGrids.get(key));
        }
        return result.toString();
    }

    /** Trims the oldest messages; locks the list itself, which its other writers also lock. */
    public static void deleteArrayListMore(ArrayList<Ft8Message> list) {
        synchronized (list) {
            while (list.size() > GeneralVariables.MESSAGE_COUNT) {
                list.remove(0);
            }
        }
    }

    /**
     * Whether the string is an integer
     *
     * @param str input string
     * @return true if integer, otherwise false
     */

    public static boolean isInteger(String str) {
        if (str != null && !"".equals(str.trim()))
            return str.matches("^[0-9]*$");
        else
            return false;
    }

    /**
     * Output audio sample type (not available in network mode)
     */
    public  enum AudioOutputBitMode{
        Float32,
        Int16
    }
	
	/**
     * Create a temp file.
     *
     * @param context Context
     * @param prefix  prefix
     * @param suffix  extension
     * @return the File
     */
    public static File getTempFile(Context context, String prefix, String suffix) {
        File tempDir = context.getExternalCacheDir();
        if (tempDir == null) {
            // can't get the temp directory
            Log.e(TAG, "Failed to create temp file: no temp directory");
            return null;
        }

        try {
            //tempFile.deleteOnExit(); // deleted when the VM exits
            return File.createTempFile(prefix, suffix, tempDir);
        } catch (IOException e) {
            Log.e(TAG, "Failed to create temp file: " + e.getMessage());
            return null;
        }
    }

    /**
     * Write text to a file
     *
     * @param file File
     * @param data text
     */
    public static void writeToFile(File file, String data) {
        FileOutputStream fileOutputStream = null;
        try {
            fileOutputStream = new FileOutputStream(file, true);
            fileOutputStream.write(data.getBytes());
            Log.e(TAG, "File data written");
        } catch (IOException e) {
            Log.e(TAG, String.format("File write error: %s", e.getMessage()));
        } finally {
            try {
                if (fileOutputStream != null) {
                    fileOutputStream.close();
                }
            } catch (IOException e) {
                Log.e(TAG, String.format("Error closing file: %s", e.getMessage()));
            }
        }
    }


    /**
     * Save a packet cache file
     *
     * @param context context
     * @param prefix  prefix
     * @param suffix  extension
     * @param data    data
     * @return the File
     */
    public static File writeToTempFile(Context context, String prefix, String suffix, String data) {
        File file = getTempFile(context, prefix, suffix);
        writeToFile(file, data);
        if (file != null) {
            file.deleteOnExit(); // deleted when the VM exits
        }
        return file;
    }


    /**
     * Delete a directory
     *
     * @param dir directory
     * @return true if deleted
     */
    public static boolean deleteDir(File dir) {
        if (dir == null) return false;
        if (dir.isDirectory()) {
            String[] children = dir.list();
            if (children != null) {
                for (String child : children) {
                    boolean success = deleteDir(new File(dir, child));
                    if (!success) {
                        return false;
                    }
                }
            }
        }
        return dir.delete();
    }

    public static void clearCache(Context context) {
        try {
            File dir = context.getExternalCacheDir();
            deleteDir(dir);
        } catch (Exception e) {
            // Handle exception
        }
    }
	
	
	
	// Candidate list------------------------------------------------------------------------------------
	
	// take one call candidate
	public static Map<String, Object> getCandidateInfo_CQME(Boolean Newest) {
		
		if (GeneralVariables.candidateCallSignList_CQME.isEmpty()) {
			return null; // null if the list is empty
		}
		
		
		Map<String, Object> candidateInfo;
		
		if (Newest) {
				// take the last entry
				candidateInfo = GeneralVariables.candidateCallSignList_CQME.remove(GeneralVariables.candidateCallSignList_CQME.size() - 1);
			} else {
				// find the entry with the highest "order"
				int maxOrderIndex = 0;
				int maxOrder = (int) GeneralVariables.candidateCallSignList_CQME.get(0).get("order");

				for (int i = 1; i < GeneralVariables.candidateCallSignList_CQME.size(); i++) {
					int currentOrder = (int) GeneralVariables.candidateCallSignList_CQME.get(i).get("order");
					if (currentOrder >= maxOrder) { // >= rather than > so the latest of equally high orders wins
						maxOrder = currentOrder;
						maxOrderIndex = i;
					}
				}

				// remove and take the highest-"order" entry
				candidateInfo = GeneralVariables.candidateCallSignList_CQME.remove(maxOrderIndex);
			}

        Map<String, Object> result = new HashMap<>();
        result.put("callSign", candidateInfo.get("callSign"));
        result.put("order", candidateInfo.get("order"));
        result.put("freq", candidateInfo.get("freq"));
        result.put("seq", candidateInfo.get("seq"));
        result.put("snr", candidateInfo.get("snr"));
		result.put("maidengrid", candidateInfo.get("maidengrid"));
		result.put("msgtext", candidateInfo.get("msgtext"));
		
		// also remove duplicates of this candidate
		delOneCandidateInfo_CQME((String) candidateInfo.get("callSign"));
		
        return result;
    }
	
	/** Stations hidden with a swipe, and when: auto-calling skips them for the "Exclude QSOs" window. */
	private static final Map<String, Long> hiddenCallsigns = new ConcurrentHashMap<>();
	public static final androidx.lifecycle.MutableLiveData<Integer> mutableHiddenCount =
			new androidx.lifecycle.MutableLiveData<>(0);

	public static void hideCallsign(String callsign) {
		if (callsign == null || callsign.isEmpty() || callsign.startsWith("<")) return;
		hiddenCallsigns.put(callsign, UtcTimer.getSystemTime());
		delOneCandidateInfo_CQME(callsign);
		mutableHiddenCount.postValue(hiddenCallsigns.size());
	}

	public static void clearHiddenCallsigns() {
		hiddenCallsigns.clear();
		mutableHiddenCount.postValue(0);
	}

	/** True while the swipe-hide is inside the window chosen under "Exclude QSOs". */
	public static boolean isHiddenCallsign(String callsign) {
		Long hiddenAt = hiddenCallsigns.get(callsign);
		if (hiddenAt == null) return false;
		if (hiddenUntilExpired(hiddenAt, UtcTimer.getSystemTime(), qsoFilterOpt)) return true;
		hiddenCallsigns.remove(callsign);
		mutableHiddenCount.postValue(hiddenCallsigns.size());
		return false;
	}

	/** Exclude QSOs options: 0 all time, 1/4/8 hours, today (UTC), 30 days, 365 days. */
	public static boolean hiddenUntilExpired(long hiddenAt, long now, int option) {
		final long hour = 3_600_000L, day = 24 * hour;
		switch (option) {
			case 1: return now - hiddenAt < hour;
			case 2: return now - hiddenAt < 4 * hour;
			case 3: return now - hiddenAt < 8 * hour;
			case 4: return Math.floorDiv(now, day) == Math.floorDiv(hiddenAt, day);
			case 5: return now - hiddenAt < 30 * day;
			case 6: return now - hiddenAt < 365 * day;
			default: return true;
		}
	}

	// remove one entry from the candidate list
	public static void delOneCandidateInfo_CQME(String callSign) {
		Iterator<Map<String, Object>> iterator = GeneralVariables.candidateCallSignList_CQME.iterator();

		while (iterator.hasNext()) {
			Map<String, Object> topCandidate = iterator.next(); // current element

			String candedateCallSign = (String) topCandidate.get("callSign");

			if (callSign.equals(candedateCallSign)) {
				iterator.remove();
			}
		}
    }
	
	
	// add to the candidate list
	public static void addOneCandidateInfo(String fromCallsign,
											int Order,
											float freq,
											int seq,
											int snr,
											String maidenGrid,
											String msgText
											) {
												
		boolean updated = false;
		
		if(fromCallsign == null || fromCallsign.trim().isEmpty())
		{
			LogExt.d(TAG, "Can add Empty CallSign to candidate List");
			return;
		}
			
		
		// cap the queue at 200
		while (GeneralVariables.candidateCallSignList_CQME.size() >= 200) {
            GeneralVariables.candidateCallSignList_CQME.remove(0); // drop the oldest
            LogExt.d(TAG, "Removed oldest candidate due to queue size exceeding MaxQueue");
        }
		
		
		
		if( Order <4 && fromCallsign!="..."){ // only order <= 3 qualifies; 4 and 5 count as done
			/*
			Map<String, Object> candidate = new HashMap<>();
			candidate.put("callSign", fromCallsign);
			candidate.put("order",  Order);
			candidate.put("freq", freq);
			candidate.put("seq", seq);
			candidate.put("snr", snr);
			GeneralVariables.candidateCallSignList.add(candidate);
			Log.d(TAG,"==Add Candedate Call Sign =========:"+fromCallsign +" Order:"+ Order ); 	
			*/
			
			// check whether the callsign is already listed
			for (Map<String, Object> candidate : GeneralVariables.candidateCallSignList_CQME) {
				String existingCallSign = (String) candidate.get("callSign");

				if (existingCallSign.equals(fromCallsign)) {
					int existingOrder = (int) candidate.get("order");

					// already listed with a higher order: update
					if (Order > existingOrder) {
						candidate.put("order", Order);
						candidate.put("freq", freq);
						candidate.put("seq", seq);
						candidate.put("snr", snr);
						candidate.put("maidengrid", maidenGrid);
						candidate.put("msgtext", msgText);
						
						LogExt.d(TAG, "==Updated Candedate Call Sign =========:" + fromCallsign + " Order:" + Order);
					}
					candidate.put("heard", UtcTimer.getSystemTime()); // still calling us
					updated = true; // mark handled
					break;
				}
			}

			// not listed yet: add
			if (!updated) {
				Map<String, Object> candidate = new HashMap<>();
				candidate.put("callSign", fromCallsign);
				candidate.put("order", Order);
				candidate.put("freq", freq);
				candidate.put("seq", seq);
				candidate.put("snr", snr);
				candidate.put("maidengrid", maidenGrid);
				candidate.put("msgtext", msgText);
				candidate.put("heard", UtcTimer.getSystemTime());
				GeneralVariables.candidateCallSignList_CQME.add(candidate);
				LogExt.d(TAG, "==Added Candedate Call Sign =========:" + fromCallsign + " Order:" + Order);
			}
				
			
			
			
		}
    }
	
	
	
	
	
	
	// init the error log file handle
	public static void initLogFile(Context context) {
		try {
			File logFile = new File(context.getFilesDir(), LOG_FILE_NAME);
			logWriter = new BufferedWriter(new FileWriter(logFile, true));
			
			
			// record start time
			programStartTimeMillis = System.currentTimeMillis();
			startTimeStr = fullTimeFormatter_yymmddhhmmss.format(new Date(programStartTimeMillis));
		
		} catch (IOException e) {
			e.printStackTrace();
		}
	}
	
	public static String DurationStr(){
		long crashTimeMillis = System.currentTimeMillis();
		String crashTimeStr = fullTimeFormatter_yymmddhhmmss.format(new Date(crashTimeMillis));
		// uptime (ms to h:m)
		long durationMillis = crashTimeMillis - programStartTimeMillis;
		long hours = durationMillis / (1000 * 60 * 60);
		long minutes = (durationMillis / (1000 * 60)) % 60;
		long seconds = (durationMillis / 1000) % 60;
		
		String durationStr = String.format(Locale.US, "%d h %d min %d s", hours, minutes, seconds);
		return durationStr;
	}

	// write the error log
    public static void writeErrorLog(Context context, String logContent) {
		
		
		//String crashTimeStr = fullTimeFormatter_yymmddhhmmss.format(new Date(crashTimeMillis));
		/*
		// uptime (ms to h:m)
		long durationMillis = crashTimeMillis - programStartTimeMillis;
		long hours = durationMillis / (1000 * 60 * 60);
		long minutes = (durationMillis / (1000 * 60)) % 60;
		long seconds = (durationMillis / 1000) % 60;
		String durationStr = String.format(Locale.US, "%d h %d min %d s", hours, minutes, seconds);
		*/
		String durationStr = DurationStr();
		
		long crashTimeMillis = System.currentTimeMillis();
		String crashTimeStr = fullTimeFormatter_yymmddhhmmss.format(new Date(crashTimeMillis));
        try (FileOutputStream fos = context.openFileOutput(LOG_FILE_NAME, Context.MODE_PRIVATE);
             OutputStreamWriter writer = new OutputStreamWriter(fos)) {
			writer.write("===== App Version: " + BuildConfig.VERSION_NAME + "\n");  // include the version
			writer.write("===== App Started at " + startTimeStr + " =====\n");
			writer.write("===== App Crashed at " + crashTimeStr + " =====\n");
			writer.write("Uptime: " + durationStr + "\n");
            writer.write(logContent);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
	
	/**
     * Read ft8tw_log.txt
     *
     * @param context application Context
     * @return error log contents
     */
    public static String readErrorLog(Context context) {
        File logFile = new File(context.getFilesDir(), LOG_FILE_NAME);

        if (!logFile.exists()) {
            return null; // no log
        }

        StringBuilder stringBuilder = new StringBuilder();
        try (FileInputStream fis = new FileInputStream(logFile);
             InputStreamReader isr = new InputStreamReader(fis);
             BufferedReader reader = new BufferedReader(isr)) {

            String line;
			int maxLines = 500; // or cap the length
			int lineCount = 0;
			
            while ((line = reader.readLine()) != null) {
                stringBuilder.append(line).append("\n");
				lineCount++;
				if (lineCount >= maxLines) break;
            }
			reader.close();

        } catch (IOException e) {
            Log.e("LogUtil", "Error reading log file", e);
            return null;
        }

        return stringBuilder.toString();
    }
	
	// Write log
	
	/** Synchronized: called from many threads, and the throttle map and SimpleDateFormat are not thread-safe. */
	public static synchronized void log(String tag, String message) {

		
        // standard Log output
        Log.d(tag, message);
		
		if (logWriter == null) {
			Log.d(tag, "Log file not init!!!");
			return;
		}
		
		// Skip a repeat of the same tag+message that comes too soon
		String key = tag + message;
		long now = System.currentTimeMillis();
		long lastTime = throttledLogMap.getOrDefault(key, 0L);

		if (now - lastTime < MIN_LOG_INTERVAL_MS) {
			return;
		}
		throttledLogMap.put(key, now);
		
		
		

		// Write the line to the log file
		try {
			logWriter.write(timeFormatter.format(new Date()) + " " + tag + ": " + message + "\n");
			logWriter.flush();
		} catch (IOException e) {
			Log.e(TAG, "Failed to write log to file", e);
		}
    }
	
	// Clear the log file
    public static void clearLogFile() {
        File logFile = new File(getMainContext().getFilesDir(), LOG_FILE_NAME);
        try (FileWriter writer = new FileWriter(logFile, false)) { // false = overwrite
            // overwriting empties the file
            writer.write("");
            Log.d("CustomLog", "Log file cleared successfully.");
        } catch (IOException e) {
            Log.e("CustomLog", "Failed to clear log file", e);
        }
    }
	
	
	
	public static String getLocalIpAddress() {
		try {
			for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements();) {
				NetworkInterface intf = en.nextElement();
				for (Enumeration<InetAddress> enumIpAddr = intf.getInetAddresses(); enumIpAddr.hasMoreElements();) {
					InetAddress inetAddress = enumIpAddr.nextElement();
					if (!inetAddress.isLoopbackAddress() && inetAddress instanceof Inet4Address) {
						return inetAddress.getHostAddress();
					}
				}
			}
		} catch (SocketException ex) {
			//Log.e("IP Address", ex.toString());
		}
		return "127.0.0.1";
	}
	
	public  static void sendToSSE(String tag,String debugMode, String message){
		if (GeneralVariables.sseServer != null) {
			GeneralVariables.sseServer.addMonitorMessage(tag , debugMode, message);
		}
	}
	public  static void SendtoSSE_field(String fieldName , String fieldValue){
		if (GeneralVariables.sseServer != null) {
			GeneralVariables.sseServer.addMonitorMessage_field(fieldName,fieldValue);
		}
	}
	
}



