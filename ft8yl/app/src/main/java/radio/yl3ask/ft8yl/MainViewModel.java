package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;
import radio.yl3ask.ft8yl.digibrig.HamlibModels;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;

import radio.yl3ask.ft8yl.radio.RadioController;
/**
 * -----2022.5.6-----fGetQTHRunnable
 * MainViewModel decodes FT8 signals and holds decoding state. Lives for the whole app lifecycle.
 * 1. Total decoded count: decoded_counter and mutable_Decoded_CounterdisconnectRig. Recordings in
 * consecutive slots overlap and the second one fails, so the previous slot's recording is stopped before the next starts. As a result each recording
 * starts about 300 ms after the slot start (measured on the emulator) and is typically about 14.77 s long
 * <p>
 *
 * 2023-08-16 DS1UFX (based on v0.9): added (tr)uSDX audio over CAT support.
 *
 * @author BG7YOZ
 * @date 2022.8.22
 * 2025/11/18 fixed Transmit still being null when transmitting
 */

import static radio.yl3ask.ft8yl.GeneralVariables.getStringFromResource;

import android.Manifest;
import android.content.pm.PackageManager;
import androidx.core.app.ActivityCompat;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import radio.yl3ask.ft8yl.callsign.CallsignDatabase;
import radio.yl3ask.ft8yl.callsign.CallsignInfo;
import radio.yl3ask.ft8yl.callsign.OnAfterQueryCallsignLocation;
import radio.yl3ask.ft8yl.connector.BluetoothRigConnector;
import radio.yl3ask.ft8yl.connector.CableConnector;
import radio.yl3ask.ft8yl.connector.CableSerialPort;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import radio.yl3ask.ft8yl.connector.FlexConnector;
import radio.yl3ask.ft8yl.connector.IComWifiConnector;
import radio.yl3ask.ft8yl.connector.X6100Connector;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.database.OnAfterQueryFollowCallsigns;
import radio.yl3ask.ft8yl.database.OperationBand;
import radio.yl3ask.ft8yl.flex.FlexRadio;
import radio.yl3ask.ft8yl.ft8listener.FT8SignalListener;
import radio.yl3ask.ft8yl.ft8listener.OnFt8Listen;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.OnDoTransmitted;
import radio.yl3ask.ft8yl.ft8transmit.OnTransmitSuccess;
import radio.yl3ask.ft8yl.html.LogHttpServer;
import radio.yl3ask.ft8yl.icom.WifiRig;
import radio.yl3ask.ft8yl.log.QSLCallsignRecord;
import radio.yl3ask.ft8yl.log.QSLRecord;
import radio.yl3ask.ft8yl.log.SWLQsoList;
import radio.yl3ask.ft8yl.log.ThirdPartyService;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.rigs.FlexNetworkRig;
import radio.yl3ask.ft8yl.rigs.IcomRig;
import radio.yl3ask.ft8yl.rigs.InstructionSet;
import radio.yl3ask.ft8yl.rigs.OnRigStateChanged;
import radio.yl3ask.ft8yl.rigs.XieGu6100NetRig;
import radio.yl3ask.ft8yl.rigs.XieGu6100Rig;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;
import radio.yl3ask.ft8yl.timer.OnUtcTimer;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ToastMessage;
import radio.yl3ask.ft8yl.wave.HamRecorder;
import radio.yl3ask.ft8yl.x6100.X6100Radio;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.log.PSKReporter; // PSKReporter

import android.app.Application;
import androidx.lifecycle.AndroidViewModel;
import androidx.annotation.NonNull;

import java.util.function.Consumer;

import android.location.Location;
import android.location.LocationListener;
import android.os.Bundle;
import android.content.Context;
import androidx.core.app.ActivityCompat;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import java.util.Date;
import java.text.SimpleDateFormat;
import java.util.Locale;

import android.app.Activity;

import android.os.Looper;

import android.os.SystemClock;
import android.os.Build;

import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.timer.GprmcUdpReceiver;
import radio.yl3ask.ft8yl.maidenhead.LatLng;
import java.net.DatagramSocket;
import java.util.concurrent.atomic.AtomicBoolean;

//public class MainViewModel extends ViewModel {
//public class MainViewModel extends AndroidViewModel {	
//public class MainViewModel {
public class MainViewModel extends AndroidViewModel {	
	/* 0817 private static MainViewModel instance = null;
	*/
	
	// whether the recording permission is granted
	public final MutableLiveData<Boolean> audioPermissionGranted = new MutableLiveData<>(false);
	private boolean recorderInitialized = false;
	public final MutableLiveData<Boolean> coreInitialized = new MutableLiveData<>(false);
	public final MutableLiveData<Boolean> isReady = new MutableLiveData<>(false);
	private boolean coreInitStarted = false;
    private volatile boolean cleared;
	
	public MutableLiveData<Boolean> showFloatView = new MutableLiveData<>(true);
	
	
	
	
	
	public void onAudioPermissionGranted() {
        //audioPermissionGranted.postValue(true);
		//audioPermissionGranted.setValue(true); // setValue so it takes effect immediately
		audioPermissionGrantedFlag = true;
		handler.post(() -> {
			audioPermissionGranted.setValue(true);
			tryStartAudioPipeline();
		});
		
		
        //tryStartAudioPipeline();
    }
	
	private void tryStartAudioPipeline() {
        if (cleared) return;
		LogExt.d("MainViewModel", "tryStartAudioPipeline() called");
		LogExt.d("MainViewModel", "audioPermissionGranted=" + audioPermissionGranted.getValue());
		LogExt.d("MainViewModel", "configIsLoaded=" + configIsLoaded);
		
	    if (coreInitStarted) {
			LogExt.d("BOOT", "tryStartAudioPipeline() ignored, already started");
			return;
		}
		
		
        if (recorderInitialized) return;
		
        if (!Boolean.TRUE.equals(audioPermissionGranted.getValue())) return;
        if (!configIsLoaded) return;

		LogExt.d("MainViewModel", ">>> initAll()");
		coreInitStarted = true;

        initRecorderAndTimers();
        recorderInitialized = true;
    }
	
	
	
	
	
	private final Application application;
	
	private final Handler handler = new Handler(Looper.getMainLooper());
	
	

	
	
	
	
	/*
	private MainViewModel(Application application) {
    this.application = application;
    initAll();  // all constructor initialization moved here
	}
	*/
	public MainViewModel(@NonNull Application application) {
        super(application);
        this.application = application;
		//initAll();  // all constructor initialization moved here
		initBasics();   // only database, LiveData defaults, etc.; starts nothing
    }
	
	private void initBasics() {
		LogExt.d(TAG, "initBasics()");

		databaseOpr = DatabaseOpr.getInstance(getContext(), "data.db");
		// Resume online-log uploads left from earlier runs (Wavelog, QRZ).
		radio.yl3ask.ft8yl.log.UploadQueue.start(getContext(), databaseOpr.getDb());
		mutableIsDecoding.postValue(false);
		mutableIsFlexRadio.setValue(false);
		mutableIsXieguRadio.setValue(false);
		mutableFt8MessageList.setValue(ft8Messages);
	}
	
	
	
	/* 0817
	public static synchronized void initialize(Application application) {
		if (instance == null) {
				instance = new MainViewModel(application);
		}
	}*/
	
	/*public static MainViewModel getInstance() {
		if (instance == null) {
			throw new IllegalStateException("MainViewModel not initialized");
		}
		return instance;
	}
	*/
	
	
	
    String TAG = "MainViewModel";
    public boolean configIsLoaded = false;
	private boolean audioPermissionGrantedFlag = false;
	
	public PSKReporter pskReport; // shared PSKReporter instance

    private static MainViewModel viewModel = null;//current instance
    //public static Application application;

    /** Shared across Activities: set by MainActivity, read by GridTrackerMainActivity */
    public static void setMainInstance(MainViewModel vm) { viewModel = vm; }
    public static MainViewModel getMainInstance() { return viewModel; }


    //public int decoded_counter = 0;//total decoded count
    public final ArrayList<Ft8Message> ft8Messages = new ArrayList<>();//message list
    private ArrayList<Ft8Message> earlyFt8Messages = new ArrayList<>();
    private final MutableLiveData<Boolean> earlyFt8RowsChanged = new MutableLiveData<>();

    /**
     * Our transmission while on air, shown as the last row of the Decode and Calling lists.
     * When it ends it moves into both lists as a "Sent" row. Null when not transmitting.
     */
    public final MutableLiveData<Ft8Message> transmitRow = new MutableLiveData<>();
    private final androidx.lifecycle.Observer<Boolean> transmittingObserver = on -> {
        if (Boolean.TRUE.equals(on)) showTransmitRow(); else finishTransmitRow();
    };

    private void showTransmitRow() {
        FT8TransmitSignal signal = ft8TransmitSignal;
        Ft8Message current = signal == null ? null : signal.getCurrentMessage();
        if (current == null) return;
        Ft8Message row = new Ft8Message(current);
        row.isTransmitRow = true;
        row.utcTime = UtcTimer.getSystemTime();
        row.band = GeneralVariables.band;
        lastMapTransmission = row;
        transmitRow.setValue(row);
        // ponytail: fixed safety net in case the end of transmission is never reported
        long slotMs = GeneralVariables.isFT4 ? 7500 : 15000;
        handler.postDelayed(() -> { if (transmitRow.getValue() == row) finishTransmitRow(); }, slotMs + 2000);
    }

    /** The transmission ended: keep it in its slot in both lists as a sent record. */
    private void finishTransmitRow() {
        Ft8Message row = transmitRow.getValue();
        if (row == null || row.transmitDoneAt != 0) return;
        row.transmitDoneAt = android.os.SystemClock.elapsedRealtime();
        synchronized (ft8Messages) { ft8Messages.add(row); }
        synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(row); }
        transmitRow.setValue(null);
        mutableFt8MessageList.setValue(ft8Messages);
        mutableTransmitMessagesCount.setValue(1);
    }

    public LiveData<Boolean> getEarlyFt8RowsChanged() {
        return earlyFt8RowsChanged;
    }

    public ArrayList<Ft8Message> getDecodeDisplayMessages() {
        synchronized (ft8Messages) {
            ArrayList<Ft8Message> rows = new ArrayList<>(ft8Messages);
            rows.addAll(earlyFt8Messages);
            return rows;
        }
    }

    public UtcTimer UiUtcClockTimer;//timer that triggers synchronized actions


    //public CallsignDatabase callsignDatabase = null;//callsign info database
    public DatabaseOpr databaseOpr;//database for config and related data


    public MutableLiveData<Integer> mutable_Decoded_Counter = new MutableLiveData<>();//total decoded count
    public int currentDecodeCount = 0;//count decoded this time
    public MutableLiveData<ArrayList<Ft8Message>> mutableFt8MessageList = new MutableLiveData<>();//message list
    public MutableLiveData<Long> timerSec = new MutableLiveData<>();//current UTC time; update rate set by UtcTimer, about 100 ms when idle
    public MutableLiveData<Boolean> mutableIsRecording = new MutableLiveData<>();//recording
    public MutableLiveData<Boolean> mutableHamRecordIsRunning = new MutableLiveData<>();//HamRecord running
    public MutableLiveData<Float> mutableTimerOffset = new MutableLiveData<>();//time offset of this slot
    public MutableLiveData<Boolean> mutableIsDecoding = new MutableLiveData<>();//triggers marking in the spectrum view
    // Final receive batches only. Empty slots must also replace the previous map activity.
    private final MutableLiveData<ArrayList<Ft8Message>> mapDecodes = new MutableLiveData<>();

    // A final decode can arrive after PTT has dropped and transmitRow has been cleared.
    private volatile Ft8Message lastMapTransmission;

    public boolean wasMapTransmitSlot(long utc) {
        Ft8Message tx = lastMapTransmission;
        return tx != null && tx.band == GeneralVariables.band
                && (tx.signalFormat == FT8Common.FT4_MODE) == GeneralVariables.isFT4
                && tx.getSlotStartUtc() == utc;
    }

    public LiveData<ArrayList<Ft8Message>> getMapDecodes() {
        return mapDecodes;
    }

    public ArrayList<Ft8Message> currentMessages = null;//messages decoded this slot (drawn on the spectrum)

    public MutableLiveData<Boolean> mutableIsFlexRadio = new MutableLiveData<>();//is a Flex radio
    public MutableLiveData<Boolean> mutableIsXieguRadio = new MutableLiveData<>();//is a Xiegu radio

    private final ExecutorService getQTHThreadPool = Executors.newCachedThreadPool();
    private final ExecutorService sendWaveDataThreadPool = Executors.newCachedThreadPool();
    /** Radio PTT I/O runs here in order: off the main thread, and a key can't overtake a pending unkey. */
    private final ExecutorService pttExecutor = Executors.newSingleThreadExecutor();
    private final GetQTHRunnable getQTHRunnable = new GetQTHRunnable(this);
	
	// decode duration (ms)
    private volatile long lastDecodeAt;
    public boolean hasRecentDecode() {
        long at = lastDecodeAt;
        return at != 0 && android.os.SystemClock.elapsedRealtime() - at < (GeneralVariables.isFT4 ? 22500 : 45000);
    }
	private final MutableLiveData<Long> decodeDurationMs = new MutableLiveData<>(0L);
	public LiveData<Long> getDecodeDurationMs() {
		return decodeDurationMs;
	}
	
	

	//progress state for shared-log generation
    public MutableLiveData<String> mutableShareInfo=new MutableLiveData<>("");//share status
    public MutableLiveData<Integer> mutableSharePosition=new MutableLiveData<>(0);//current share position
    public MutableLiveData<Boolean> mutableShareRunning=new MutableLiveData<>(false);//generating share data
    public MutableLiveData<Integer> mutableShareCount=new MutableLiveData<>(0);//total shared
    public MutableLiveData<Boolean> mutableImportShareRunning=new MutableLiveData<>(false);//importing shared data

	// GPS_TIME
	private final MutableLiveData<Long> utcOffsetUpdate = new MutableLiveData<>();
	public LiveData<Long> getUtcOffsetUpdate() {
		return utcOffsetUpdate;
	}
	public void notifyUtcOffsetUpdated(long offset) {
		utcOffsetUpdate.postValue(offset);
	}


    public HamRecorder hamRecorder;//recorder
    public FT8SignalListener ft8SignalListener;//listens for and decodes FT8 signals
    public FT8TransmitSignal ft8TransmitSignal; // transmit signal; null after onCleared()

    /** Null-safe: the signal is cleared with the ViewModel while observers may still run. */
    public boolean isTransmitAudioActive() {
        FT8TransmitSignal signal = ft8TransmitSignal;
        return signal != null && signal.isTransmitAudioActive();
    }
    public SpectrumListener spectrumListener;//draws the spectrum
    public boolean markMessage = true;//mark messages toggle

    //rig control method
    public OperationBand operationBand = null;
	private boolean BT2isConnecting = false;  // tracks the current BT connection state
	private boolean BTisDisConnecting = false;  // tracks the current BT connection state

    private SWLQsoList swlQsoList = new SWLQsoList();//SWL QSOs seen, to avoid duplicates
	
	


    public MutableLiveData<ArrayList<CableSerialPort.SerialPort>> mutableSerialPorts = new MutableLiveData<>();
    private ArrayList<CableSerialPort.SerialPort> serialPorts;//serial port list
    public volatile BaseRig baseRig;//rig
	
    private final OnRigStateChanged onRigStateChanged = new OnRigStateChanged() {
	//private final OnRigStateChanged baseRigCallback = new OnRigStateChanged() {	
        @Override
        public void onDisconnected() {
            stopListening();
            validatedRadio = null;
            confirmedNetworkSimplex = null;
            radioPanel.postValue(null);
            //rig disconnected
			LogExt.d(TAG, getStringFromResource(R.string.disconnect_rig) +" " + GeneralVariables.btListen);
			
			if(GeneralVariables.btListen) {
				ToastMessage.show(getStringFromResource(R.string.disconnect_rig));
				//GeneralVariables.sendToSSE("⚠️Disconnected from rig");
				baseRig.SSE_disConnect(TAG ); //"⚠️Disconnected from rig
				GeneralVariables.btListen=false;
				//GeneralVariables.hasShownUsbSelectDialog=false;
			}
        }

        @Override
        public void onConnected() {
            //rig connected
			//GeneralVariables.sendToSSE(TAG); //"ℹ️Connected to rig "
			
			// --- guard: avoid a crash if baseRig isn't initialized ---
			if (baseRig == null) {
				GeneralVariables.sendToSSE("MainViewModel", "E",
					"⚠️ baseRig is null in onConnected() — skipping SSE_connect");
				return;
			}
			
			
			
            BaseRig connectedRig = baseRig;
            confirmedNetworkSimplex = null;
            if (connectedRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig)
                ((radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig) connectedRig).readInitialState();
            if (connectedRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig
                    || connectedRig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig) {
                validatedRadio = null;
                SplitProfile profile = splitProfile;
                queueRouteCommand(rig -> {
                    if (profile != splitProfile) throw new java.io.IOException("Radio connection changed");
                    txPolicy = profile.restore(rig);
                    if (useG90Compatibility()) {
                        applyReceiveMode(rig, application.getSharedPreferences("radio_modes", 0)
                                .getString("phone", "USB"));
                    } else {
                        applyMgmMode(rig);
                    }
                });
            }
            refreshRadioPanel();
			baseRig.SSE_connect(TAG ); //"ℹ️Connected to rig "
			if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG) GeneralVariables.btListen=true;
			ToastMessage.show(getStringFromResource(R.string.connected_rig));
			
			
			
			
			
			
        }

        @Override
        public void onPttChanged(boolean isOn) {
			//GeneralVariables.sendToSSE("ℹ️ "+ TAG +" onPttChanged:" + isOn);
			baseRig.SSE_onPttChanged(TAG , isOn);

        }

        @Override
        public void onFreqChanged(long freq) {
			// SSE
			baseRig.SSE_onFreqChanged(TAG ,freq );
					
            onOperatingFrequency(freq, true);
            GeneralVariables.btListen = true;
            if (!(baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)
                    && !(baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig)) refreshRadioPanel();

        }

        @Override
        public void onRunError(String message) {
			//GeneralVariables.sendToSSE("⚠️onRunError:" + message);
			//baseRig.SSE_show( TAG , "onRunError:" + message );
            //rig communication error
			LogExt.e(TAG , String.format(getStringFromResource(R.string.radio_communication_error),message ) );
                    
            ToastMessage.show(String.format(getStringFromResource(R.string.radio_communication_error)
                    , message));
			GeneralVariables.btListen=false;
        }
		
    };

    //message list for transmitting
    //public ArrayList<Ft8Message> transmitMessages = new ArrayList<>();
    //public MutableLiveData<ArrayList<Ft8Message>> mutableTransmitMessages = new MutableLiveData<>();
    public MutableLiveData<Integer> mutableTransmitMessagesCount = new MutableLiveData<>();



    //*********log query state********************
    public boolean logListShowCallsign = false;//log query list display style
    public String queryKey = "";//query keyword
    public int queryFilter = 0;//filter: 0 all, 1 confirmed, 2 unconfirmed
    public MutableLiveData<Integer> mutableQueryFilter = new MutableLiveData<>();
    public ArrayList<QSLCallsignRecord> callsignRecords = new ArrayList<>();
    //public ArrayList<QSLRecordStr> qslRecords=new ArrayList<>();
    //********************************************
    //followed callsigns
    //public ArrayList<String> followCallsign = new ArrayList<>();


    //log management HTTP server
    private  LogHttpServer httpServer;

    /**
     * Get the single MainViewModel instance, which lives for the whole app lifecycle.
     *
     * @param owner ViewModelStoreOwner, usually an Activity or Fragment.
     * @return MainViewModel the MainViewModel instance
     */
	/*
    public static MainViewModel getInstance(ViewModelStoreOwner owner) {
        if (viewModel == null) {
            viewModel = new ViewModelProvider(owner).get(MainViewModel.class);
        }
        return viewModel;
    }*/
	
	
	
	public Context getContext() {
		//return getApplication().getApplicationContext();
		return application.getApplicationContext();
	}
	

    /**
     * The MainViewModel constructor:
     * 1. Creates a UTC-synced clock (UtcTimer, built on Timer and TimerTask). Callbacks are multithreaded, so mind thread safety.
     * 2. Creates the mutable decoded message list.
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    //public MainViewModel() {
		

	/*
	public MainViewModel(@NonNull Application application) {
        super(application); // must call the superclass constructor	
	*/
	
	private void initRecorderAndTimers() {
		// the real initialization is in initAll(); just delegate for now
		//initAll();
		new Handler(Looper.getMainLooper()).post(() -> {
			initAll();
		});
		
	}
	
	private void initAll() {
        if (cleared) return;
		//Context context = application.getApplicationContext();
        //load config
        //databaseOpr = DatabaseOpr.getInstance(GeneralVariables.getMainContext()
        //        , "data.db");
		
		LogExt.d("BOOT", ">>> initAll() ENTER");
		//UiUtcClockTimer.start();
		
		if (UiUtcClockTimer != null) {
			UiUtcClockTimer.start();
		} else {
			LogExt.i("BOOT", "❌ utcTimer is null, skip start()");
		}
		
		
		
		LogExt.d(TAG, "startListen(): initAll-----------------------------");
		
		databaseOpr = DatabaseOpr.getInstance(getContext() , "data.db");
				

        mutableIsDecoding.postValue(false);//decoding state
        //create the recorder
        if (spectrumListener != null) spectrumListener.close();
        hamRecorder = new HamRecorder(null);
		
		GeneralVariables.hamRecorder = hamRecorder;
		
        
		// Select the configured source before starting the recorder.
        if (!hamRecorder.isRunning()) {
            if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
                hamRecorder.setDataFromLan();
            }
            hamRecorder.startRecord();
        }
		
		
		
		//GeneralVariables.sendToSSE(TAG ,":hamRecorder.startRecord();");
		LogExt.d(TAG , "Call hamRecorder.startRecord()");

        mutableIsFlexRadio.setValue(false);
        mutableIsXieguRadio.setValue(false);

        // timer for the clock display and UTC sync
        UiUtcClockTimer = new UtcTimer(1000, utc -> {
            timerSec.postValue(utc);
            mutableIsRecording.postValue(hamRecorder.isRunning());
            mutableHamRecordIsRunning.postValue(hamRecorder.isRunning());
        });
		
		
		//sync time with Microsoft's NTP server
        //UtcTimer.syncTime(null);
		
        UiUtcClockTimer.start();

        

        mutableFt8MessageList.setValue(ft8Messages);

        //create the listener; its callbacks handle decoding, transmitting, adding followed callsigns, etc.
		if (ft8SignalListener != null) {
			ft8SignalListener.close();  // stop the timer
			ft8SignalListener = null;
		}
		
		
        ft8SignalListener = new FT8SignalListener(databaseOpr, new OnFt8Listen() {
            @Override
            public void beforeListen(long utc) {
                if (!GeneralVariables.phoneMode) mutableIsDecoding.postValue(true);
            }

            @Override
            public void onEarlyDecode(ArrayList<Ft8Message> messages) {
                if (GeneralVariables.phoneMode && !messages.isEmpty()) return;
                synchronized (ft8Messages) {
                    if (earlyFt8Messages.isEmpty() && messages.isEmpty()) return;
                    for (Ft8Message message : messages) message.isEarlyDecode = true;
                    earlyFt8Messages = messages;
                    if (spectrumListener != null) spectrumListener.setEarlyMessages(messages);
                }
                earlyFt8RowsChanged.postValue(true);
            }

			// after decoding
            @Override
            public void afterDecode(long utc, float time_sec, int sequential
                    , ArrayList<Ft8Message> messages, boolean isDeep) {
                if (GeneralVariables.phoneMode) mapDecodes.postValue(new ArrayList<>());
                else if (!wasMapTransmitSlot(utc)) mapDecodes.postValue(new ArrayList<>(messages));
                if (GeneralVariables.phoneMode || messages.isEmpty()) {
                    onEarlyDecode(new ArrayList<>());
                    return;
                }
                for (Ft8Message message : messages) FT8ForegroundService.incomingCall(message);
                synchronized (ft8Messages) {
                    earlyFt8Messages.clear();
                    ft8Messages.addAll(messages);//add messages to the list

				//Log.d(TAG, "!!!ft8Messages size: " + ft8Messages.size());
                GeneralVariables.deleteArrayListMore(ft8Messages);//trim to the maximum number of displayable messages
				}
                mutableFt8MessageList.postValue(ft8Messages);//notify the UI
                mutableTimerOffset.postValue(time_sec);//time offset of this decode

				if (ft8TransmitSignal != null) { // skip if null
					findIncludedCallsigns(messages);//add matching messages to the call list
				}
				
				// 

                // Keep display annotations out of the decoded reports list.
                currentMessages = new ArrayList<>(messages);

                // while transmitting, show the TX message on the waterfall
                if (ft8TransmitSignal != null
                        && ft8TransmitSignal.isTransmitting()
                        && ft8TransmitSignal.getCurrentMessage() != null) {
                    if (currentMessages == null) {
                        currentMessages = new ArrayList<>();
                    }
                    currentMessages.add(ft8TransmitSignal.getCurrentMessage());
                }

                if (spectrumListener != null) spectrumListener.addMessages(currentMessages);

				int maxTransmitDelay = GeneralVariables.isFT4 ? 1500 : 2400; // FT4 TX is 6 s, so allow 7.5-6=1.5 s; FT8 TX is 12.6 s, so allow 15-12.6=2.4 s
				if ( ft8TransmitSignal != null  && ft8TransmitSignal.isActivated() ){
					Long timecost = getDecodeDurationMs().getValue();
					
					if (timecost == null) {
						LogExt.d(TAG, "decodeDurationMs is null, skip transmit parse");
						return;
					}
					
					if (timecost
                                                        + GeneralVariables.pttDelay <= maxTransmitDelay)
														//+ GeneralVariables.transmitDelay <= maxTransmitDelay)
                                                        //+ GeneralVariables.transmitDelay <= 2000)
						{
							ft8TransmitSignal.parseMessages(messages);//parse and handle messages
						}
					else
						LogExt.e(TAG, "Too late: "+ (timecost + GeneralVariables.pttDelay) );
					//	{
					//		// past the call deadline
					//		ToastMessage.show("Over transmit limit!");
					//	}
															
				}
				
				
				

                if (isDeep) {
                    currentDecodeCount += messages.size();
                } else {
                    currentDecodeCount = messages.size();
                }

                mutableIsDecoding.postValue(false);//decoding state; triggers marking in the spectrum view


                getQTHRunnable.messages = messages;
				if (!getQTHThreadPool.isShutdown()) {
					getQTHThreadPool.execute(getQTHRunnable);//look up locations on the thread pool
				}

                //this also signals message list changes
                mutable_Decoded_Counter.postValue(
                        currentDecodeCount);//tell the UI the total count

                if (GeneralVariables.saveSWLMessage) {
                    databaseOpr.writeMessage(messages);//write SWL messages to the database
                }
                //detect SWL QSOs and save them to qsoList in SWLQSOTable
                if (GeneralVariables.saveSWL_QSO) {
                    // A locked copy: swipe-delete can shrink ft8Messages while this walks it by index.
                    ArrayList<Ft8Message> decoded;
                    synchronized (ft8Messages) { decoded = new ArrayList<>(ft8Messages); }
                    swlQsoList.findSwlQso(messages, decoded, new SWLQsoList.OnFoundSwlQso() {
                        @Override
                        public void doFound(QSLRecord record) {
                            databaseOpr.addSWL_QSO(record);//save the SWL QSO to the database
                            ToastMessage.show(record.swlQSOInfo());
                        }
                    });
                }
                //extract callsign-to-grid mappings and add them to the table
                getCallsignAndGrid(messages);
				
				
				// BV6LC
				//int frequency =  (int)GeneralVariables.band;        // frequency
				String swVersion=GeneralVariables.VERSION;
				String myCallSign=GeneralVariables.myCallsign;
				String myGrid=GeneralVariables.getMyGrid();
				
				if(GeneralVariables.enablePskSpot){
				// init pskReport
					if (pskReport == null) { // Init Psk Class
						try {
							pskReport = new PSKReporter(
								GeneralVariables.myCallsign,  // receiver callsign
								GeneralVariables.getMyGridBySetting(),   // receiver grid
								3,                          // transmit mode
																GeneralVariables.antenna,           // antenna
								GeneralVariables.APP_NAME + " " + GeneralVariables.VERSION, // software name
								GeneralVariables.rigName // device name
							);
							//Log.d(TAG, "PSKReporter initialized successfully.#############################################");
						} catch (Exception e) {
							LogExt.e(TAG, "Failed to initialize PSKReporter: " + e.getMessage()+"#########################################");
						}
						
						//if (GeneralVariables.sseServer != null) {
						GeneralVariables.sseServer.addMonitorMessage(TAG , "D","sendReportAsync");
						//}
						
						pskReport.sendReportAsync();	
					}
					else{
						pskReport.updateReceiverData(GeneralVariables.myCallsign,GeneralVariables.getMyGridBySetting(),GeneralVariables.antenna,GeneralVariables.rigName);
					}

					
					for (Ft8Message message : messages) {
						// get callsigns and other info
						String fromCallsign = message.getCallsignFrom(); // sender callsign
                        if (GeneralVariables.checkIsMyCallsign(fromCallsign)) continue;
						String toCallsign = message.getCallsignTo();     // receiver callsign
						//System.out.println(" ------------------ msg_frq:"+message.freq_hz+ " Freq:" +" gred:"+message.maidenGrid +" Band:" +message.band);
						
						String grid = message.getMaidenheadGrid(databaseOpr);
						String snr = message.getdB().replaceAll("[^\\d-]", "").trim(); // strip non-digits
						int snrInt = Integer.parseInt(snr);
						byte snrByte = (byte) snrInt;


						// example: log the message contents
						/*
						Log.d("DecodeResult", "From: [" + fromCallsign + "], To: " + toCallsign 
									+ ", Grid: " + grid + ", DB: " + snr + ", Frequency: " + message.band
									+ " Ver:" + swVersion + " MyCallSign:" + myCallSign +
									" MyGrid:"+myGrid + " Band:"+ ((int) message.band )
									+ " GV BAND:" + ((int)GeneralVariables.band)
									);		
						*/
						try {
							pskReport.addReport(fromCallsign, snrInt, 00, (int) message.band + (int) message.freq_hz, System.currentTimeMillis() / 1000, "FT8",grid);	
							
							
							//GeneralVariables.sendToSSE(fromCallsign);
						} catch (Exception e) {
							e.printStackTrace();

						}
					}
					if(pskReport.firstTime() || GeneralVariables.enablePskSpotChange){
						 Log.d(TAG, "Started PSK Reporter");
						 GeneralVariables.sendToSSE(TAG , "I", "ℹ️ Send Report to Psk Async");
						 //GeneralVariables.sseServer.addMonitorMessage("Send Report to Psk Async");
						
						 GeneralVariables.enablePskSpotChange=false;
					} // upload right away on first reception
				}
				
            }
        });
		
		ft8SignalListener.setOnDecodeTimingListener(costMs -> {
            lastDecodeAt = android.os.SystemClock.elapsedRealtime();
			decodeDurationMs.postValue(costMs);
		});



        ft8SignalListener.setOnWaveDataListener((duration, startMonoMs, checkpointMs, onCheckpoint, onDone) -> {
            if (hasReceiveInput())
                hamRecorder.getVoiceData(duration, true, checkpointMs, onCheckpoint, onDone, startMonoMs);
            else LogExt.d(TAG, "No receive audio; slot not captured");
        });

        ft8SignalListener.startListen(); 

        //spectrum listener
        spectrumListener = new SpectrumListener(hamRecorder, this::hasReceiveInput);


        //create the transmitter; callbacks: before TX, after TX, after QSL
        ft8TransmitSignal = new FT8TransmitSignal(databaseOpr, new OnDoTransmitted() {
            private boolean needControlSco() {// whether the control mode needs Bluetooth SCO audio
                if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
                    return false;
                }
                if (GeneralVariables.controlMode != ControlMode.CAT) {
                    return true;
                }
                return baseRig != null;
            }

            @Override
            public void onBeforeTransmit(Ft8Message message, int functionOder) {
                if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG && (GeneralVariables.controlMode == ControlMode.CAT
                        || GeneralVariables.controlMode == ControlMode.RTS
                        || GeneralVariables.controlMode == ControlMode.DTR)) {
                    final BaseRig baseRig = MainViewModel.this.baseRig;
                    if (baseRig != null) awaitPtt(pttExecutor.submit(() -> {
                        //if (GeneralVariables.connectMode != ConnectMode.NETWORK) stopSco();
                        // btListen=true keeps the BT SCO channel so the audio reaches the radio over BT
                        if (needControlSco() && !GeneralVariables.btListen) stopSco();
                        // BT audio: switch to COMMUNICATION mode so the AudioTrack goes over SCO
                        if (GeneralVariables.btListen) {
                            AudioManager am = (AudioManager) getContext()
                                    .getSystemService(Context.AUDIO_SERVICE);
                            if (am != null) am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                        }
                        if (GeneralVariables.connectMode == ConnectMode.NETWORK
                                && (confirmedNetworkSimplex != baseRig || baseRig.getFreq() != message.band))
                            throw new IllegalStateException("Radio connection or RX dial changed before transmit");
                        // This task can wait behind other CAT work: check again right before keying.
                        FT8TransmitSignal tx = ft8TransmitSignal;
                        if (MainViewModel.this.baseRig != baseRig || tx == null || !tx.mayKey(message))
                            throw new FT8TransmitSignal.KeySkipped("transmission cancelled or slot passed before keying");
                        baseRig.setPTT(true);
                    }), ft8TransmitSignal);
                }
                // The lists show our transmission as a transient row (transmitRow), not a logged message.
            }

            @Override
            public void onAfterTransmit(Ft8Message message, int functionOder) {
                if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) return;
                if (GeneralVariables.controlMode == ControlMode.CAT
                        || GeneralVariables.controlMode == ControlMode.RTS
                        || GeneralVariables.controlMode == ControlMode.DTR) {
                    final BaseRig baseRig = MainViewModel.this.baseRig;
                    if (baseRig == null) return;
                    Runnable release = () -> {
                        // A radio left keyed is the worst outcome: retry at once, then stop transmitting.
                        RuntimeException failure = null;
                        for (int attempt = 0; attempt < 3; attempt++) {
                            try {
                                baseRig.setPTT(false);
                                failure = null;
                                break;
                            } catch (RuntimeException error) {
                                failure = error;
                                try { Thread.sleep(300); }
                                catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                            }
                        }
                        if (failure != null) {
                            Log.e(TAG, "Could not release radio PTT", failure);
                            FT8TransmitSignal tx = ft8TransmitSignal;
                            if (tx != null) tx.setActivated(false);
                            ToastMessage.show("The radio may still be transmitting: PTT release failed ("
                                    + failure.getMessage() + "). Transmit is off; check the radio.");
                        }
                        //if (GeneralVariables.connectMode != ConnectMode.NETWORK) startSco();
                        if (needControlSco() && !GeneralVariables.btListen) startSco();
                        // BT audio: back to NORMAL mode
                        if (GeneralVariables.btListen) {
                            AudioManager am = (AudioManager) getContext()
                                    .getSystemService(Context.AUDIO_SERVICE);
                            if (am != null) am.setMode(AudioManager.MODE_NORMAL);
                        }
                    };
                    // Closing: run the unkey here rather than drop it.
                    try { pttExecutor.execute(release); }
                    catch (java.util.concurrent.RejectedExecutionException closing) { release.run(); }
                }
            }

            @Override public boolean validatesTransmitRf() {
                return baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig
                        || GeneralVariables.connectMode == ConnectMode.DIGIBRIG;
            }

            @Override
            public RadioController.Plan onPrepareLocalTransmit(long receiveHz, float audioHz) throws java.io.IOException {
                BaseRig rig = baseRig;
                if (GeneralVariables.connectMode == ConnectMode.NETWORK
                        && (rig == null || confirmedNetworkSimplex != rig || !rig.isConnected()))
                    throw new java.io.IOException("Confirm simplex in the radio panel before transmitting");
                if (!(rig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)) return null;
                requireValidatedRadio(rig);
                awaitPtt(pttExecutor.submit(() -> { }), ft8TransmitSignal); // a pending unkey clears the prepared plan
                return ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) rig)
                        .prepareForTransmit(receiveHz, audioHz);
            }

            @Override
            public void onPrestageDigibrig(long receiveHz, int audioHz) {
                BaseRig rig = baseRig;
                try { requireValidatedRadio(rig); } catch (java.io.IOException pending) { return; }
                if (rig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig
                        && ((radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig) rig).isModeReady()
                        && rig.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                    ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector)rig.getConnector())
                            .prestageHamlibTransmit(receiveHz, audioHz);
            }

            @Override
            public RadioController.Plan onPrepareDigibrigTransmit(long receiveHz, int audioHz) throws java.io.IOException {
                if (baseRig == null || !(baseRig.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector))
                    throw new java.io.IOException("Digibrig connection unavailable");
                requireValidatedRadio(baseRig);
                radio.yl3ask.ft8yl.digibrig.DigibrigConnector connector =
                        (radio.yl3ask.ft8yl.digibrig.DigibrigConnector) baseRig.getConnector();
                if (!(baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig))
                    throw new java.io.IOException("Hamlib CAT session unavailable");
                if (!((radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig) baseRig).isModeReady())
                    throw new java.io.IOException("Radio mode is not ready");
                return connector.prepareHamlibTransmit(receiveHz, audioHz);
            }

            @Override
            public void onTransmitDigibrig(float[] samples, int pttDelayMillis, radio.yl3ask.ft8yl.radio.RadioController.Plan plan,
                                   java.util.function.IntConsumer progress) throws java.io.IOException {
                if (baseRig == null || !(baseRig.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector))
                    throw new java.io.IOException("Digibrig connection unavailable");
                radio.yl3ask.ft8yl.digibrig.DigibrigConnector connector =
                        (radio.yl3ask.ft8yl.digibrig.DigibrigConnector) baseRig.getConnector();
                if (!(baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig))
                    throw new java.io.IOException("Hamlib CAT session unavailable");
                radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig selectedRig =
                        (radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig) baseRig;
                connector.transmitHamlib(samples, GeneralVariables.volumePercent, pttDelayMillis,
                        plan, progress, action -> selectedRig.runIfModeReady(() -> {
                            if (baseRig != selectedRig || selectedRig.getConnector() != connector)
                                throw new java.io.IOException("Radio connection changed");
                            action.check();
                        }));
            }

            @Override
            public void onTransmitByWifi(Ft8Message msg) {
                if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
                    if (baseRig != null) {
                        if (baseRig.isConnected()) {
                            //send network packets on the thread pool
                            final BaseRig rig = baseRig;
                            sendWaveDataThreadPool.execute(() -> { if (rig != null) rig.sendWaveData(msg); });
                        }
                    }
                }
            }

        }, new OnTransmitSuccess() {//on a successful QSO
            @Override
            public void doAfterTransmit(QSLRecord qslRecord) {
                databaseOpr.addQSL_Callsign(qslRecord);//record both the callsign and the QSL
				// Online logbooks: queued durably and retried until each confirms (or reports a duplicate).
				radio.yl3ask.ft8yl.log.UploadQueue.enqueue(qslRecord);
                if (qslRecord.getToCallsign() != null) {//add the worked zone to the zone list
                    GeneralVariables.callsignDatabase.getCallsignInformation(qslRecord.getToCallsign()
                            , new OnAfterQueryCallsignLocation() {
                                @Override
                                public void doOnAfterQueryCallsignLocation(CallsignInfo callsignInfo) {
                                    GeneralVariables.addDxcc(callsignInfo.DXCC);
                                    GeneralVariables.addItuZone(callsignInfo.ITUZone);
                                    GeneralVariables.addCqZone(callsignInfo.CQZone);
                                }
                            });
                }
            }
        });
        ft8TransmitSignal.mutableIsTransmitting.observeForever(transmittingObserver);
	
        // Start the HTTP log server
        httpServer = new LogHttpServer(this, LogHttpServer.DEFAULT_PORT);
        try {
            httpServer.start(30000); // 30 s socket read timeout so slow phone-browser uploads aren't cut off (default 5 s)
        } catch (IOException e) {
            LogExt.e(TAG, "http server error:" + e.getMessage());
        }
		
		GeneralVariables.ft8TransmitSignal =ft8TransmitSignal;
		
		
        if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
            new Thread(() -> {
                try {
                    radio.yl3ask.ft8yl.digibrig.PairingStore.SavedPairing saved =
                            new radio.yl3ask.ft8yl.digibrig.PairingStore(application).load();
                    if (saved == null) {
                        ToastMessage.show("Select Digibrig and pair to reconnect");
                        return;
                    }
                    handler.post(() -> {
                        if (!cleared && GeneralVariables.connectMode == ConnectMode.DIGIBRIG && baseRig == null)
                            connectDigibrig(saved.address, saved.material);
                    });
                } catch (java.io.IOException error) {
                    LogExt.e(TAG, "Could not restore Digibrig pairing", error);
                    ToastMessage.show("Could not restore Digibrig pairing; select it again");
                }
            }, "digibrig-restore").start();
        }

		coreInitialized.postValue(true);
		LogExt.d("BOOT", "coreInitialized = true");
		
    }
	

    public void setTransmitIsFreeText(boolean isFreeText) {
        if (ft8TransmitSignal != null) {
            ft8TransmitSignal.setTransmitFreeText(isFreeText);
        }
    }

    public boolean getTransitIsFreeText() {
        if (ft8TransmitSignal != null) {
            return ft8TransmitSignal.isTransmitFreeText();
        }
        return false;
    }


    /**
     * Add matching messages to the call list
     *
     * @param messages messages
     */
    private synchronized void findIncludedCallsigns(ArrayList<Ft8Message> messages) {
        LogExt.d(TAG, "findIncludedCallsigns: looking up followed callsigns");
		
		if (ft8TransmitSignal == null) return; // avoid a crash
		
		/*
        if (ft8TransmitSignal.isActivated() && ft8TransmitSignal.sequential != UtcTimer.getNowSequential()) {
            return;
        }*/
		
        int count = 0;
        for (Ft8Message msg : messages) {
            //involves my callsign or a followed callsign
            //if (msg.getCallsignFrom().equals(GeneralVariables.myCallsign)
            if (GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom()) 			//sent by me
                    //|| msg.getCallsignTo().equals(GeneralVariables.myCallsign)
                    || GeneralVariables.checkIsMyCallsign(msg.getCallsignTo()) 		//addressed to me
                    || GeneralVariables.callsignInFollow(msg.getCallsignFrom())		// sender is a followed callsign
                    || (GeneralVariables.callsignInFollow(msg.getCallsignTo()) && (msg.getCallsignTo() != null))
                    //|| (GeneralVariables.autoFollowCQ && msg.checkIsCQ())) 			{//is CQ and following CQ is allowed
					||  msg.checkIsCQ()) 											{//is CQ
                //check whether the callsign was already worked
                msg.isQSL_Callsign = GeneralVariables.checkQSLCallsign(msg.getCallsignFrom());
				msg.isFollow_Callsign = GeneralVariables.callsignInFollow(msg.getCallsignFrom());
				
                if (!GeneralVariables.checkIsExcludeCallsign(msg.callsignFrom)) {//add only if not an excluded prefix
                    count++;
                    synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(msg); }
                }
            }
        }
        GeneralVariables.deleteArrayListMore(GeneralVariables.transmitMessages);//trim excess messages
        //mutableTransmitMessages.postValue(GeneralVariables.transmitMessages);
        mutableTransmitMessagesCount.postValue(count);
    }

    /**
     * Clear the transmit message list
     */
    public void clearTransmittingMessage() {
        synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.clear(); }
        mutableTransmitMessagesCount.postValue(0);
    }


    /**
     * Extract callsign-to-grid mappings from messages
     *
     * @param messages message list
     */
    private void getCallsignAndGrid(ArrayList<Ft8Message> messages) {
        for (Ft8Message msg : messages) {
            if (GeneralVariables.checkFun1(msg.extraInfo)) {//is it a grid
                //write to the database if missing from or different in the in-memory table
                if (!GeneralVariables.getCallsignHasGrid(msg.getCallsignFrom(), msg.maidenGrid)) {
                    databaseOpr.addCallsignQTH(msg.getCallsignFrom(), msg.maidenGrid);//write to the database
                }
                GeneralVariables.addCallsignAndGrid(msg.getCallsignFrom(), msg.maidenGrid);
            }
        }
    }

    /**
     * Clear the message list
     */
    public void clearFt8MessageList() {
        mapDecodes.postValue(new ArrayList<>());
        synchronized (ft8Messages) {
            earlyFt8Messages.clear();
            ft8Messages.clear();
            if (spectrumListener != null) spectrumListener.setEarlyMessages(earlyFt8Messages);
        }
        mutable_Decoded_Counter.postValue(ft8Messages.size());
        mutableFt8MessageList.postValue(ft8Messages);
    }


    /**
     * Add a callsign to the followed list
     *
     * @param callsign callsign
     */
    public void addFollowCallsign(String callsign) {
        synchronized (GeneralVariables.followCallsign) {
            if (GeneralVariables.followCallsign.contains(callsign)) return;
            GeneralVariables.followCallsign.add(callsign);
        }
        databaseOpr.addFollowCallsign(callsign);
    }


    /**
     * Load the followed callsigns from the database
     */
    public void getFollowCallsignsFromDataBase() {
        databaseOpr.getFollowCallsigns(new OnAfterQueryFollowCallsigns() {
            @Override
            public void doOnAfterQueryFollowCallsigns(ArrayList<String> callsigns) {
                synchronized (GeneralVariables.followCallsign) {
                    for (String s : callsigns) {
                        if (!GeneralVariables.followCallsign.contains(s)) {
                            GeneralVariables.followCallsign.add(s);
                        }
                    }
                }
            }
        });
    }


    /**
     * Set the operating frequency (only acts when the radio is connected)
     */
    public final MutableLiveData<Boolean> phoneMode = new MutableLiveData<>(GeneralVariables.phoneMode);
    public final MutableLiveData<Boolean> listening = new MutableLiveData<>(false);
    private final radio.yl3ask.ft8yl.wave.ReceiveMonitor receiveMonitor =
            new radio.yl3ask.ft8yl.wave.ReceiveMonitor();
    private volatile BaseRig monitoredRig;
    private final java.util.concurrent.atomic.AtomicLong networkAudioGeneration =
            new java.util.concurrent.atomic.AtomicLong();

    public void setOperatingMode(boolean phone, boolean ft4) {
        if (ft8TransmitSignal == null || isTransmitAudioActive()) return;
        boolean changed = phone != GeneralVariables.phoneMode;
        ft8TransmitSignal.setActivated(false);
        GeneralVariables.phoneMode = phone;
        GeneralVariables.receiveContext.incrementAndGet();
        phoneMode.setValue(phone);
        if (phone) {
            ft8SignalListener.stopListen();
            mutableIsDecoding.postValue(false);
        } else {
            stopListening();
            if (ft4 != GeneralVariables.isFT4) {
                databaseOpr.writeConfig("ft4ft8Mode", ft4 ? "0" : "1", null);
                // FT4 has its own dial frequencies.
                OperationBand.clearInstance();
                operationBand = OperationBand.getInstance(application, ft4);
                GeneralVariables.bandListIndex = OperationBand.getIndexByFreq(GeneralVariables.band, ft4, true);
                GeneralVariables.mutableBandChange.postValue(GeneralVariables.bandListIndex);
            }
            GeneralVariables.setIsFT4(ft4);
            if (ft8SignalListener.isListening()) ft8SignalListener.restartTimer();
            else ft8SignalListener.startListen();
            ft8TransmitSignal.restartTimer();
        }
        if (changed && isRigConnected()) {
            String modulation = application.getSharedPreferences("radio_modes", 0)
                    .getString(phone ? "phone" : "mgm", phone ? "USB" : "PKTUSB");
            requestReceiveMode(modulation);
        }
    }

    public DigibrigConnector receiveDigibrig() {
        BaseRig rig = baseRig;
        BaseRigConnector connector = rig == null ? null : rig.getConnector();
        return connector instanceof DigibrigConnector ? (DigibrigConnector) connector : null;
    }

    private boolean hasReceiveInput() {
        if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG) return true;
        DigibrigConnector connector = receiveDigibrig();
        // Longer than One UI's 1-3 s freezes: right after one the capture can run before the
        // audio thread has delivered anything, and the slot is still in the recorder's history.
        return connector != null && connector.hasRecentAudio(4_000);
    }

    public boolean canListen() {
        return GeneralVariables.phoneMode && isRigConnected()
                && (GeneralVariables.connectMode == ConnectMode.DIGIBRIG
                || GeneralVariables.connectMode == ConnectMode.NETWORK);
    }

    public void startListening() {
        if (!canListen()) return;
        monitoredRig = baseRig;
        receiveMonitor.start(() -> {
            monitoredRig = null;
            listening.postValue(false);
            ToastMessage.show("Could not play radio audio");
        });
        listening.setValue(true);
    }

    public void stopListening() {
        monitoredRig = null;
        receiveMonitor.stop();
        listening.postValue(false);
    }

    private void receiveNetworkAudio(long generation, int count, float[] samples) {
        if (generation != networkAudioGeneration.get()) return;
        hamRecorder.doOnWaveDataReceived(count, samples);
        if (monitoredRig != null && monitoredRig == baseRig && GeneralVariables.phoneMode)
            receiveMonitor.offer(count, samples);
    }

    // Bind compatibility to the connected model, never a pending spinner choice.
    private volatile HamlibModels.Model connectedModel;
    private volatile SplitProfile splitProfile;
    private volatile HamlibRig validatedRadio;

    private void selectSplitProfile(String endpoint, HamlibModels.Model model) {
        validatedRadio = null;
        txPolicy = RadioController.Policy.FIXED_DIAL;
        splitProfile = new SplitProfile(application.getSharedPreferences("split_routes", 0), endpoint,
                model.id, model.usesCivAddress() ? GeneralVariables.civAddress : -1);
    }

    private void requireValidatedRadio(BaseRig owner) throws java.io.IOException {
        HamlibRig current = hamlib(owner);
        if (current == null || current != validatedRadio)
            throw new java.io.IOException("Confirm radio split settings before transmitting");
    }
    private volatile String mappedPhoneMode;

    private boolean useG90Compatibility() {
        HamlibModels.Model model = connectedModel;
        return GeneralVariables.phoneMode && model != null && model.isG90()
                && application.getSharedPreferences(HamlibModels.PREFERENCES, 0)
                    .getBoolean(HamlibModels.G90_ACC, false);
    }

    public String hardwareReceiveMode(String requested) {
        HamlibModels.Model model = connectedModel;
        return model == null ? requested : model.receiveMode(requested, GeneralVariables.phoneMode,
                useG90Compatibility());
    }

    public String selectedReceiveMode(String actual) {
        HamlibModels.Model model = connectedModel;
        return model != null && useG90Compatibility()
                ? model.originalPhoneMode(actual, mappedPhoneMode) : actual;
    }

    private void applyReceiveMode(radio.yl3ask.ft8yl.hamlib.HamlibRig rig, String requested)
            throws java.io.IOException {
        boolean phone = GeneralVariables.phoneMode;
        String actual = hardwareReceiveMode(requested);
        rig.setReceiveMode(actual);
        BaseRig owner = baseRig;
        if (phone != GeneralVariables.phoneMode || owner == null || rig != hamlib(owner)) return;
        mappedPhoneMode = actual.equals(requested) ? null : requested;
        GeneralVariables.receiveContext.incrementAndGet();
        if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
        // Keep the user's choice separate from the mode reported by CAT.
        application.getSharedPreferences("radio_modes", 0).edit()
                .putString(phone ? "phone" : "mgm", requested).apply();
    }

    public void requestReceiveMode(String mode) {
        boolean phone = GeneralVariables.phoneMode;
        queueRadioCommand(rig -> {
            if (phone == GeneralVariables.phoneMode) applyReceiveMode(rig, mode);
        }, false);
    }

    public void onG90CompatibilityChanged() {
        HamlibModels.Model model = connectedModel;
        if (model == null || !model.isG90() || !GeneralVariables.phoneMode || !isRigConnected()) return;
        queueRadioCommand(rig -> {
            if (!GeneralVariables.phoneMode || connectedModel != model) return;
            String actual = rig.read(false).rxMode;
            String requested = model.originalPhoneMode(actual, mappedPhoneMode);
            if (!actual.equals(hardwareReceiveMode(requested))) applyReceiveMode(rig, requested);
        }, false);
    }

    public final MutableLiveData<RadioPanelState> radioPanel = new MutableLiveData<>();
    private final java.util.concurrent.ScheduledExecutorService radioCommands =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
    private volatile BaseRig confirmedNetworkSimplex;
    private BaseRig observedRadioOwner;
    private RadioController.State observedRadio;
    private volatile RadioController.Policy txPolicy = RadioController.Policy.FIXED_DIAL;

    public static final class RadioPanelState {
        public final RadioController.State radio;
        public final long[] vfos;
        public final boolean canSetSplit, nativeNetwork;
        public final RadioController.Policy policy;
        final BaseRig owner;
        final radio.yl3ask.ft8yl.hamlib.HamlibRig backend;

        public boolean automaticDial() {
            return radio != null && ((radio.split == RadioController.Split.ON && policy == RadioController.Policy.CENTER_TONE)
                    || (radio.split == RadioController.Split.OFF && policy == RadioController.Policy.FAKE_IT));
        }

        public boolean usesCachedTxDial() { return backend != null && backend.usesCachedTxDial(); }

        /** The TX dial minus the RX dial for this tone: 0 in simplex or when the TX dial is unknown. */
        public long txDialOffsetHz(float toneHz) {
            if (radio == null || radio.rxHz <= 0) return 0;
            if (automaticDial()) return RadioController.centeredDial(radio.rxHz, toneHz) - radio.rxHz;
            if (radio.split == RadioController.Split.ON && radio.txHz > 0) return radio.txHz - radio.rxHz;
            return 0;
        }

        public boolean hasRadio() { return owner != null && owner.isConnected(); }

        public boolean sameSession(RadioPanelState other) {
            return other != null && owner == other.owner && backend == other.backend;
        }

        public boolean sameRoute(RadioPanelState other) {
            return sameSession(other) && (radio == null ? other.radio == null
                    : other.radio != null && radio.sameRoute(other.radio));
        }

        RadioPanelState(RadioController.State radio, long[] vfos, boolean canSetSplit,
                        boolean nativeNetwork, RadioController.Policy policy, BaseRig owner,
                        radio.yl3ask.ft8yl.hamlib.HamlibRig backend) {
            this.radio = radio;
            this.vfos = vfos;
            this.canSetSplit = canSetSplit;
            this.nativeNetwork = nativeNetwork;
            this.policy = policy;
            this.owner = owner;
            this.backend = backend;
        }
    }

    private radio.yl3ask.ft8yl.hamlib.HamlibRig hamlib(BaseRig rig) throws java.io.IOException {
        if (rig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)
            return ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) rig).rig();
        if (rig != null && rig.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
            return ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) rig.getConnector()).hamlibRig();
        return null;
    }

    private interface RadioCommand {
        void run(radio.yl3ask.ft8yl.hamlib.HamlibRig rig) throws java.io.IOException;
    }

    private void publishRadio(BaseRig owner, radio.yl3ask.ft8yl.hamlib.HamlibRig rig)
            throws java.io.IOException {
        if (baseRig != owner) return;
        if (rig == null) {
            radioPanel.postValue(new RadioPanelState(null, new long[0], false,
                    owner != null && GeneralVariables.connectMode == ConnectMode.NETWORK, txPolicy, owner, null));
            return;
        }
        publishRadio(owner, rig, rig.read(false));
    }

    private void publishRadio(BaseRig owner, radio.yl3ask.ft8yl.hamlib.HamlibRig rig,
                              RadioController.State state) throws java.io.IOException {
        if (owner != baseRig || hamlib(owner) != rig) return;
        HamlibModels.Model model = connectedModel;
        String requested = mappedPhoneMode;
        if (requested != null && (model == null || !GeneralVariables.phoneMode
                || !requested.equals(model.originalPhoneMode(state.rxMode, requested)))) mappedPhoneMode = null;
        GeneralVariables.receiveSpectrum = ReceiveSpectrum.fromMode(state.rxMode);
        if (owner != observedRadioOwner || observedRadio == null || observedRadio.rxVfo != state.rxVfo
                || !observedRadio.rxMode.equals(state.rxMode)) {
            GeneralVariables.receiveContext.incrementAndGet();
            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
        }
        observedRadioOwner = owner;
        observedRadio = state;
        if (owner.getFreq() != state.rxHz) owner.setFreq(state.rxHz);
        radioPanel.postValue(new RadioPanelState(state, rig.listVfos(), rig.canSetSplit(), false, txPolicy, owner, rig));
    }

    private void queueRadioCommand(RadioCommand command, boolean readOnly) {
        queueRadioCommand(command, readOnly, false);
    }

    private void queueRouteCommand(RadioCommand command) {
        queueRadioCommand(command, false, true);
    }

    private void queueRadioCommand(RadioCommand command, boolean readOnly, boolean validateRoute) {
        BaseRig owner = baseRig;
        if (cleared) return;
        radioCommands.execute(() -> {
            if (owner != baseRig || (!readOnly && isTransmitAudioActive())) return;
            if (readOnly && command == null && dialUpdates.hasWork()) return;
            try {
                if (owner != null && owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector
                        && !((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) owner.getConnector()).receiveCatSettled()) {
                    if (!readOnly) onRigStateChanged.onRunError("Radio is returning to receive");
                    return;
                }
                radio.yl3ask.ft8yl.hamlib.HamlibRig rig = hamlib(owner);
                if (rig == null) {
                    if (readOnly) publishRadio(owner, null);
                    else if (owner != null && owner.isConnected())
                        ToastMessage.show("This connection does not expose that radio control");
                    return;
                }
                synchronized (rig) {
                    if (owner != baseRig || hamlib(owner) != rig || isTransmitAudioActive()) return;
                    if (readOnly && command != null) {
                        command.run(rig);
                        return;
                    }
                    if (!readOnly) {
                        rig.controller().invalidatePlans();
                        if (owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                            ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) owner.getConnector()).invalidatePreparedTransmit();
                        if (command != null) command.run(rig);
                        if (owner instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)
                            ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) owner).setTxPolicy(txPolicy);
                        if (owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                            ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) owner.getConnector()).setTxPolicy(txPolicy);
                    }
                    if (readOnly)
                        publishRadio(owner, rig, rig.readActivePanel());
                    else
                        publishRadio(owner, rig);
                    if (validateRoute && owner == baseRig && hamlib(owner) == rig) {
                        validatedRadio = rig;
                        handler.post(() -> {
                            if (validatedRadio == rig && ft8TransmitSignal != null)
                                ft8TransmitSignal.prestageDigibrig();
                        });
                    }
                }
            } catch (java.io.IOException | RuntimeException error) {
                if (owner == baseRig && !readOnly) {
                    // Debug builds log the CAT bytes behind a rejected command.
                    if (owner != null && owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                        ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) owner.getConnector()).logModeFailureCatTrace();
                    onRigStateChanged.onRunError(error.getMessage());
                    GeneralVariables.mutableBandChange.postValue(GeneralVariables.bandListIndex);
                }
                // Only a lost session blanks the panel; one rejected command keeps the last known state.
                if (owner == baseRig) {
                    boolean sessionLost;
                    try { sessionLost = owner == null || !owner.isConnected() || hamlib(owner) == null; }
                    catch (java.io.IOException gone) { sessionLost = true; }
                    if (sessionLost) radioPanel.postValue(null);
                    else if (!readOnly) refreshRadioPanel();
                }
            }
        });
    }

    public final MutableLiveData<ReceiveControls> receiveControls = new MutableLiveData<>();

    public static final class ReceiveControls {
        public final String[] modes, agc;
        public final double gain, agcValue;
        public final boolean setGain;

        ReceiveControls(String[] modes, String[] agc, double gain, double agcValue, boolean setGain) {
            this.modes = modes;
            this.agc = agc;
            this.gain = gain;
            this.agcValue = agcValue;
            this.setGain = setGain;
        }
    }

    public void refreshReceiveControls() {
        receiveControls.setValue(null);
        readReceiveControls();
    }

    private void readReceiveControls() {
        queueRadioCommand(rig -> receiveControls.postValue(new ReceiveControls(
                rig.receiveModes(), rig.agcOptions(), rig.receiveLevel(true),
                rig.receiveLevel(false), rig.canSetReceiveLevel(true))), true);
    }

    public void requestReceiveLevel(boolean gain, double value) {
        queueRadioCommand(rig -> rig.setReceiveLevel(gain, value), false);
        readReceiveControls();
    }

    private static final class DialRequest {
        final RadioPanelState panel;
        final boolean tx;
        final long hz;
        DialRequest(RadioPanelState panel, boolean tx, long hz) {
            this.panel = panel;
            this.tx = tx;
            this.hz = hz;
        }
    }

    public final MutableLiveData<Long> spectrumDialPreview = new MutableLiveData<>(0L);
    private static final long NETWORK_CONFIRMATION_MS = 1500;

    public long spectrumTarget(RadioPanelState panel, boolean tx, long confirmed) {
        synchronized (dialUpdates) {
            DialRequest preview = dialUpdates.preview();
            if (preview == null || panel == null || preview.tx != tx || !panel.sameRoute(preview.panel))
                return confirmed;
            return preview.hz;
        }
    }

    private boolean spectrumGesture;
    private boolean spectrumTuning;
    private long settledSpectrumDial;
    private final Runnable finishSpectrumDialTask = this::finishSpectrumDial;
    private final radio.yl3ask.ft8yl.radio.DialUpdates<DialRequest> dialUpdates =
            new radio.yl3ask.ft8yl.radio.DialUpdates<>();

    public void beginSpectrumDialGesture() {
        synchronized (dialUpdates) {
            spectrumGesture = true;
            ToastMessage.clearFrequency();
            handler.removeCallbacks(finishSpectrumDialTask);
        }
    }

    public void endSpectrumDialGesture() {
        synchronized (dialUpdates) {
            spectrumGesture = false;
            scheduleSpectrumDialSettled();
        }
    }

    private void showFrequencyChange(long hz) {
        ToastMessage.show(String.format(getStringFromResource(R.string.current_frequency),
                BaseRigOperation.getFrequencyAllInfo(hz)));
    }

    private void scheduleSpectrumDialSettled() {
        handler.removeCallbacks(finishSpectrumDialTask);
        handler.postDelayed(finishSpectrumDialTask, 250);
    }

    private void finishSpectrumDial() {
        synchronized (dialUpdates) {
            if (spectrumGesture || dialUpdates.hasWork() || !spectrumTuning) return;
            // Network commands return before their asynchronous frequency report.
            DialRequest preview = dialUpdates.preview();
            if (preview != null && preview.panel.nativeNetwork && preview.panel.owner == baseRig
                    && preview.hz != GeneralVariables.band
                    && android.os.SystemClock.elapsedRealtime() - dialUpdates.previewTime() < NETWORK_CONFIRMATION_MS) {
                scheduleSpectrumDialSettled();
                return;
            }
            spectrumTuning = false;
            dialUpdates.clearPreview();
            spectrumDialPreview.setValue(0L);
            if (settledSpectrumDial > 0) {
                saveOperatingFrequency(settledSpectrumDial);
                String dial = radio.yl3ask.ft8yl.radio.DialFrequency.format(settledSpectrumDial) + " MHz";
                ToastMessage.showFrequency(application.getString(R.string.spectrum_rx_tuned, dial));
            }
            settledSpectrumDial = 0;
        }
    }

    public void requestSpectrumDial(RadioPanelState panel, boolean tx, long hz) {
        if (cleared || hz <= 0 || panel == null || panel.owner == null || (tx && panel.automaticDial())) return;
        synchronized (dialUpdates) {
            DialRequest request = new DialRequest(panel, tx, hz);
            boolean interactive = spectrumGesture && Looper.myLooper() == Looper.getMainLooper();
            long delay = dialUpdates.offer(request, android.os.SystemClock.elapsedRealtime(), interactive);
            if (interactive) {
                spectrumTuning = true;
                spectrumDialPreview.setValue(tx ? 0L : hz);
            }
            scheduleDial(delay);
        }
    }

    private void scheduleDial(long delay) {
        if (cleared || delay < 0) return;
        try { radioCommands.schedule(this::drainSpectrumDial, delay, java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (java.util.concurrent.RejectedExecutionException closed) { dialUpdates.discard(); }
    }

    private void drainSpectrumDial() {
        DialRequest request = dialUpdates.take(android.os.SystemClock.elapsedRealtime());
        boolean refresh = false;
        try {
            if (request != null) applySpectrumDial(request);
        } catch (java.io.IOException | RuntimeException error) {
            synchronized (dialUpdates) {
                if (!dialUpdates.hasPending()) {
                    ToastMessage.show(error.getMessage());
                    dialUpdates.clearPreview();
                    handler.post(() -> {
                        synchronized (dialUpdates) {
                            if (dialUpdates.preview() == null) spectrumDialPreview.setValue(0L);
                        }
                    });
                    refresh = true;
                }
            }
        } finally {
            synchronized (dialUpdates) {
                long delay = dialUpdates.complete(android.os.SystemClock.elapsedRealtime());
                if (delay < 0) {
                    if (!spectrumGesture) scheduleSpectrumDialSettled();
                } else {
                    scheduleDial(delay);
                }
            }
            if (refresh) refreshRadioPanel();
        }
    }

    private void applySpectrumDial(DialRequest request) throws java.io.IOException {
        RadioPanelState panel = request.panel;
        if (panel.owner != baseRig || !panel.owner.isConnected() || isTransmitAudioActive())
            throw new java.io.IOException("Radio tuning is unavailable");
        if (panel.backend == null) {
            if (request.tx || !panel.owner.tuneNetworkReceive(request.hz))
                throw new java.io.IOException("This connection cannot tune the selected VFO");
            return;
        }
        synchronized (panel.backend) {
            if (panel.owner != baseRig || panel.backend != hamlib(panel.owner)
                    || isTransmitAudioActive())
                throw new java.io.IOException("Radio session changed");
            if (panel.owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector
                    && !((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) panel.owner.getConnector()).receiveCatSettled())
                throw new java.io.IOException("Radio is returning to receive");
            RadioController.State current = request.tx ? panel.backend.read(false)
                    : panel.backend.readReceiveTuneRoute();
            if (!panel.radio.sameRoute(current)) throw new java.io.IOException("Radio VFO route changed");
            // A CAT read can outlast several drag positions. Write the latest target on this route.
            DialRequest latest = dialUpdates.takeMatching(candidate -> candidate.tx == request.tx
                    && panel.sameSession(candidate.panel) && candidate.panel.radio.sameRoute(current));
            long target = latest == null ? request.hz : latest.hz;
            panel.backend.controller().invalidatePlans();
            if (panel.owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) panel.owner.getConnector()).invalidatePreparedTransmit();
            RadioController.State confirmed;
            if (request.tx) {
                if (txPolicy != RadioController.Policy.FIXED_DIAL || current.split != RadioController.Split.ON || current.txVfo == 0)
                    throw new java.io.IOException("TX VFO is unavailable");
                if (target != current.txHz) panel.backend.writeTx(current, target);
                confirmed = target == current.txHz ? current : panel.backend.read(false);
                if (!current.sameRoute(confirmed) || confirmed.txHz != target)
                    throw new java.io.IOException("Transmit route or dial did not match");
            } else {
                if (target != current.rxHz && ft8SignalListener != null) ft8SignalListener.invalidateDsp();
                confirmed = panel.backend.tuneReceive(current, target);
            }
            publishRadio(panel.owner, panel.backend, confirmed);
        }
    }


    public void refreshRadioPanel() { queueRadioCommand(null, true); }

    private void saveRoute(RadioPanelState panel, long rx, long tx, RadioController.Policy policy) {
        SplitProfile profile = splitProfile;
        queueRouteCommand(rig -> {
            if (panel.backend != rig || panel.owner != baseRig || profile != splitProfile)
                throw new java.io.IOException("Radio connection changed");
            RadioController.State current = rig.readActivePanel();
            if (!panel.radio.sameRoute(current)) throw new java.io.IOException("Radio VFO route changed");
            validatedRadio = null;
            profile.save(rig, rx, tx, policy);
            txPolicy = policy;
            if (ft8SignalListener != null && rx != current.rxVfo) ft8SignalListener.invalidateDsp();
        });
    }

    public void requestVfoRoute(RadioPanelState panel, long rx, long tx) {
        RadioController.Policy policy = panel.policy;
        if (tx != 0 && policy == RadioController.Policy.FAKE_IT) policy = RadioController.Policy.CENTER_TONE;
        if (tx == 0 && policy == RadioController.Policy.CENTER_TONE) policy = RadioController.Policy.FIXED_DIAL;
        saveRoute(panel, rx, tx, policy);
    }

    public void requestSimplex(RadioPanelState panel, boolean fake) {
        saveRoute(panel, panel.radio.rxVfo, 0,
                fake ? RadioController.Policy.FAKE_IT : RadioController.Policy.FIXED_DIAL);
    }

    /** An explicit refresh may switch VFOs, so serialize it like a dial change. */
    public void refreshSplitDial() {
        queueRadioCommand(null, false);
    }

    public void requestTransmitDial(long hz) {
        if (hz <= 0) return;
        queueRadioCommand(rig -> {
            RadioController.State state = rig.read(false);
            if (txPolicy != RadioController.Policy.FIXED_DIAL
                    || state.split != RadioController.Split.ON || state.txVfo == 0)
                throw new java.io.IOException("No writable fixed split dial");
            rig.writeTx(state, hz);
            if (rig.read(false).txHz != hz) throw new java.io.IOException("Transmit dial did not match");
        }, false);
    }

    public void setTxPolicy(RadioPanelState panel, RadioController.Policy value) {
        if (panel.radio.split != RadioController.Split.ON || panel.radio.txVfo == 0) {
            ToastMessage.show("Choose the RX / TX pair first");
            return;
        }
        saveRoute(panel, panel.radio.rxVfo, panel.radio.txVfo, value);
    }

    public void confirmNetworkSimplex() {
        if (GeneralVariables.connectMode == ConnectMode.NETWORK && isRigConnected())
            confirmedNetworkSimplex = baseRig;
    }

    public void requestReceiveDial(long hz) {
        if (hz <= 0 || isTransmitAudioActive()) {
            GeneralVariables.mutableBandChange.postValue(GeneralVariables.bandListIndex);
            return;
        }
        long request = bandRequestGeneration.incrementAndGet();
        BaseRig rig = baseRig;
        if ((rig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig
                || rig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig) && isRigConnected()) {
            queueRadioCommand(cat -> {
                if (bandRequestGeneration.get() != request) return;
                cat.tuneReceive(hz);
                applyMgmMode(cat);
            }, false);
        } else if (rig != null && rig.isConnected() && GeneralVariables.connectMode == ConnectMode.NETWORK) {
            requestSpectrumDial(new RadioPanelState(null, new long[0], false, true, txPolicy, rig, null), false, hz);
        } else if (GeneralVariables.band != hz) {
            onOperatingFrequency(hz, false);
            setOperationBand();
        }
    }

    /** Called with a frequency the radio confirmed (or chosen offline); only that is restored on the next start. */
    private void onOperatingFrequency(long hz, boolean fromRadio) {
        boolean changed = GeneralVariables.band != hz;
        if (changed) mapDecodes.postValue(new ArrayList<>());
        if (changed && ft8SignalListener != null) ft8SignalListener.invalidateDsp();
        synchronized (dialUpdates) {
            GeneralVariables.band = hz;
            GeneralVariables.bandListIndex = OperationBand.getIndexByFreq(hz, GeneralVariables.isFT4);
            GeneralVariables.mutableBandChange.postValue(GeneralVariables.bandListIndex);
            if (fromRadio && (spectrumGesture || spectrumTuning)) {
                spectrumTuning = true;
                settledSpectrumDial = hz;
                if (!spectrumGesture) scheduleSpectrumDialSettled();
            } else {
                settledSpectrumDial = 0;
                if (fromRadio) showFrequencyChange(hz);
                if (changed) saveOperatingFrequency(hz);
            }
        }
    }

    private void saveOperatingFrequency(long hz) {
        databaseOpr.writeConfig("bandFreq", String.valueOf(hz), null);
        databaseOpr.getAllQSLCallsigns();
    }

    private final java.util.concurrent.atomic.AtomicLong bandRequestGeneration =
            new java.util.concurrent.atomic.AtomicLong();

    public void setOperationBand() {
        final long request = bandRequestGeneration.incrementAndGet();
        final BaseRig requestedRig = baseRig;
        final long requestedFrequency = GeneralVariables.band;
        if (requestedRig == null || !isRigConnected()) return;
        if (requestedRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig
                || requestedRig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig) {
            queueRadioCommand(cat -> {
                if (bandRequestGeneration.get() != request) return;
                cat.tuneReceive(requestedFrequency);
                applyMgmMode(cat);
            }, false);
            return;
        }

        Runnable tune = () -> {
            if (bandRequestGeneration.get() != request || baseRig != requestedRig
                    || GeneralVariables.band != requestedFrequency || !isRigConnected()) return;
            requestSpectrumDial(new RadioPanelState(null, new long[0], false, true, txPolicy, requestedRig, null),
                    false, requestedFrequency);
        };
        if (GeneralVariables.phoneMode) { tune.run(); return; }
        requestedRig.setUsbModeToRig();
        // Some rigs require a delay between mode and frequency commands.
        new Handler(Looper.getMainLooper()).postDelayed(tune, 800);
    }

    /** MGM keeps the radio on the saved data mode (PKTUSB by default); phone mode leaves the mode alone. */
    private void applyMgmMode(radio.yl3ask.ft8yl.hamlib.HamlibRig rig) {
        if (GeneralVariables.phoneMode) return;
        String mode = application.getSharedPreferences("radio_modes", 0).getString("mgm", "PKTUSB");
        // A mode failure must not undo a band change that already succeeded.
        try { rig.setReceiveMode(mode); }
        catch (java.io.IOException error) {
            BaseRig owner = baseRig;
            if (owner != null && owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) owner.getConnector()).logModeFailureCatTrace();
            ToastMessage.show("Could not set " + mode + ": " + error.getMessage());
        }
    }

    public void setCivAddress() {
        if (baseRig != null) {
            baseRig.setCivAddress(GeneralVariables.civAddress);
        }
    }

    public void setControlMode() {
		
        if (baseRig != null) {
			if(GeneralVariables.controlMode == ControlMode.VOX) // switching to VOX disconnects the rig
				disconnectRig(); 
			else
			    baseRig.setControlMode(GeneralVariables.controlMode);
        }
    }

	
	
	
	



    /**
     * Connect the rig over USB
     *
     * @param context context
     * @param port    serial port
     */
    public void connectCableRig(Context context, CableSerialPort.SerialPort port) {
        if (isTransmitAudioActive()) {
            ToastMessage.show("Wait for transmission to end before connecting a radio");
            return;
        }
        radio.yl3ask.ft8yl.digibrig.HamlibModels.Model model =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.resolve(application);
        if (model == null) {
            ToastMessage.show("Select a Hamlib radio model in settings");
            return;
        }
        if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
        disconnectRig();
        if (GeneralVariables.controlMode == ControlMode.VOX) GeneralVariables.controlMode = ControlMode.CAT;
        boolean digital = application.getSharedPreferences(
                radio.yl3ask.ft8yl.digibrig.HamlibModels.PREFERENCES, 0).getBoolean(
                radio.yl3ask.ft8yl.digibrig.HamlibModels.DIGITAL_MODE, true);
        radio.yl3ask.ft8yl.rigs.HamlibLocalRig rig = new radio.yl3ask.ft8yl.rigs.HamlibLocalRig(
                model.id, model.usesCivAddress() ? GeneralVariables.civAddress : -1,
                digital, model.toString(), GeneralVariables.controlMode, onRigStateChanged,
                ready -> handler.post(() -> { if (baseRig == ready) ready.readFreqFromRig(); }),
                lost -> handler.post(() -> { if (baseRig == lost && ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false); }));
        selectSplitProfile("usb/" + port.vendorId + "/" + port.productId + "/" + port.portNum, model);
        rig.setTxPolicy(txPolicy);
        connectedModel = model;
        baseRig = rig;
        CableConnector connector = new CableConnector(context, port, GeneralVariables.baudRate,
                GeneralVariables.controlMode, rig);
        rig.attachTransport(connector);
        hamRecorder.setDataFromMic();
        connector.connect();
    }

	public synchronized void disconnectRig() {
        synchronized (dialUpdates) {
            handler.removeCallbacks(finishSpectrumDialTask);
            dialUpdates.discard();
            if (settledSpectrumDial > 0) saveOperatingFrequency(settledSpectrumDial);
            settledSpectrumDial = 0;
            spectrumGesture = spectrumTuning = false;
            spectrumDialPreview.postValue(0L);
        }
        validatedRadio = null;
        connectedModel = null;
        mappedPhoneMode = null;
        RadioLinkLocks.release();
        GeneralVariables.receiveSpectrum = ReceiveSpectrum.AUDIO;
        GeneralVariables.receiveContext.incrementAndGet();
        networkAudioGeneration.incrementAndGet(); // drop late audio from the old connector
        stopListening();
        confirmedNetworkSimplex = null;
        radioPanel.postValue(null);
        if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
		LogExt.d(TAG, "### disconnectRig() called");
		try {
			if (baseRig != null) {
				LogExt.d(TAG, "# baseRig != null: " + baseRig.getClass().getSimpleName());
				baseRig.onDisconnecting();
				if (baseRig.getConnector() != null) {
					baseRig.getConnector().disconnect();  // CableConnector closes the SerialPort
				}
				baseRig = null;
			}
			else{
				LogExt.d(TAG, "# baseRig == null");
			}
		} catch (Exception e) {
			LogExt.e(TAG, "### disconnectRig error: " + e.getMessage());
		}
	}
	
	

	public void connectBluetoothRig(Context context, String btname) { // given a BT name, find the device, then connect via the overload below
		
		if (btname == null || btname.isEmpty()) {
			LogExt.e(TAG, "connectBluetoothRig: btname is null or empty, skip");
			return;
		}
		
		//BV6LC 2025/5/30

	
	
		BluetoothAdapter bluetoothAdapter;
		bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
		// check the permission is granted
		if (ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
			// ask for permission
			ToastMessage.show("Bluetooth permission is required.");
			return;
		}
		if (bluetoothAdapter == null) {
            return;
        }
		// search the phone's paired devices
		for (BluetoothDevice device : bluetoothAdapter.getBondedDevices()) {
			//if (device.getName().equals(btname) ) {
			if ( Objects.equals(btname, device.getName()) ) {	// null-safe
				connectBluetoothRig(context,device);
				//continue; // connect when found and continue
				return ; // stop once found
			}
        }
	}
    public void connectBluetoothRig(Context context, BluetoothDevice device) {
        if (isTransmitAudioActive()) {
            ToastMessage.show("Wait for transmission to end before connecting a radio");
            return;
        }
        radio.yl3ask.ft8yl.digibrig.HamlibModels.Model model =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.resolve(application);
        if (model == null) {
            ToastMessage.show("Select a Hamlib radio model in settings");
            return;
        }
        if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
        disconnectRig();
        GeneralVariables.controlMode = ControlMode.CAT;
        boolean digital = application.getSharedPreferences(
                radio.yl3ask.ft8yl.digibrig.HamlibModels.PREFERENCES, 0).getBoolean(
                radio.yl3ask.ft8yl.digibrig.HamlibModels.DIGITAL_MODE, true);
        radio.yl3ask.ft8yl.rigs.HamlibLocalRig rig = new radio.yl3ask.ft8yl.rigs.HamlibLocalRig(
                model.id, model.usesCivAddress() ? GeneralVariables.civAddress : -1,
                digital, model.toString(), GeneralVariables.controlMode, onRigStateChanged,
                ready -> handler.post(() -> { if (baseRig == ready) { setBlueToothOn(); ready.readFreqFromRig(); } }),
                lost -> handler.post(() -> { if (baseRig == lost && ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false); }));
        selectSplitProfile("bluetooth/" + device.getAddress(), model);
        rig.setTxPolicy(txPolicy);
        connectedModel = model;
        baseRig = rig;
        BluetoothRigConnector connector = new BluetoothRigConnector(context, device.getAddress(), GeneralVariables.controlMode);
        rig.attachTransport(connector);
        hamRecorder.setDataFromMic();
    }

    /**
     * Connect to an ICOM or Xiegu X6100 series rig over the network
     * @param wifiRig ICOM or Xiegu rig in Wi-Fi mode
     */
    /** Attach the selected radio's CAT rig to Digibrig. */
    public synchronized boolean connectDigibrig(String address,
            radio.yl3ask.ft8yl.digibrig.PairingMaterial pairing) {
        if (ft8TransmitSignal != null && ft8TransmitSignal.isTransmitting()) {
            ToastMessage.show("Wait for transmission to end before connecting Digibrig");
            return false;
        }
        java.util.List<radio.yl3ask.ft8yl.digibrig.HamlibModels.Model> models =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.list();
        int savedModel = application.getSharedPreferences(radio.yl3ask.ft8yl.digibrig.HamlibModels.PREFERENCES, 0)
                .getInt(radio.yl3ask.ft8yl.digibrig.HamlibModels.MODEL_ID, 0);
        radio.yl3ask.ft8yl.digibrig.HamlibModels.Model model =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.byId(models, savedModel);
        if (model == null) {
            ToastMessage.show("Select a Hamlib radio model in Digibrig settings");
            return false;
        }
        if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
        disconnectRig();
        long audioGeneration = networkAudioGeneration.get();
        GeneralVariables.connectMode = ConnectMode.DIGIBRIG;
        GeneralVariables.controlMode = ControlMode.CAT;
        selectSplitProfile("digibrig/" + address, model);
        connectedModel = model;
        baseRig = new radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig(GeneralVariables.civAddress, model.toString());
        hamRecorder.setDataFromLan();
        mutableIsFlexRadio.postValue(false);
        mutableIsXieguRadio.postValue(false);
        radio.yl3ask.ft8yl.digibrig.DigibrigConnector connector =
                new radio.yl3ask.ft8yl.digibrig.DigibrigConnector(ControlMode.CAT,
                        address, pairing.certificateDer(), pairing.token(),
                        GeneralVariables.baudRate, model.id,
                        model.usesCivAddress() ? GeneralVariables.civAddress : -1,
                        samples -> receiveNetworkAudio(audioGeneration, samples.length, samples),
                        () -> {
                            try {
                                new radio.yl3ask.ft8yl.digibrig.PairingStore(application).save(address, pairing);
                            } catch (java.io.IOException error) {
                                LogExt.e(TAG, "Could not save Digibrig pairing", error);
                                ToastMessage.show("Connected; Digibrig pairing could not be saved");
                            }
                        }, () -> {
                            lastDecodeAt = 0;
                            GeneralVariables.receiveContext.incrementAndGet();
                            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
                            if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
                        });
        connector.setTxPolicy(txPolicy);
        baseRig.setControlMode(ControlMode.CAT);
        baseRig.setOnRigStateChanged(onRigStateChanged);
        baseRig.setConnector(connector);
        LogExt.i(TAG, "Starting Digibrig session");
        RadioLinkLocks.hold(application);
        connector.connect();
        return true;
    }

    public void connectWifiRig(WifiRig wifiRig) {
		
		// BV6LC 2025/5/30
		disconnectRig();
        long audioGeneration = networkAudioGeneration.get();
		
        if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
            if (baseRig != null) {
                if (baseRig.getConnector() != null) {
                    baseRig.getConnector().disconnect();
                }
            }
        }

        GeneralVariables.controlMode = ControlMode.CAT;//network control mode
        RadioLinkLocks.hold(application);
        //ICOM and Xiegu X6100 currently share the same connector
        IComWifiConnector iComWifiConnector = new IComWifiConnector(GeneralVariables.controlMode
                ,wifiRig);
        iComWifiConnector.setOnWifiDataReceived(new IComWifiConnector.OnWifiDataReceived() {
            @Override
            public void OnWaveReceived(int bufferLen, float[] buffer) {
                receiveNetworkAudio(audioGeneration, bufferLen, buffer);
            }

            @Override
            public void OnCivReceived(byte[] data) {

            }
        });

        iComWifiConnector.connect();
        connectRig();//assign baseRig
        if (!networkRigReady(iComWifiConnector)) return;

        baseRig.setControlMode(GeneralVariables.controlMode);
        baseRig.setOnRigStateChanged(onRigStateChanged);
        baseRig.setConnector(iComWifiConnector);

        new Handler().postDelayed(new Runnable() {//connecting takes time; wait 2 s before setting the frequency
            @Override
            public void run() {
                if (baseRig != null) baseRig.readFreqFromRig();
            }
        }, 1000);
    }

    /**
     * Connect to a FlexRadio
     *
     * @param context   context
     * @param flexRadio FlexRadio object
     */
    public void connectFlexRadioRig(Context context, FlexRadio flexRadio) {
		
		//BV6LC 2025/5/30
		disconnectRig();
        long audioGeneration = networkAudioGeneration.get();
		
        if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
            if (baseRig != null) {
                if (baseRig.getConnector() != null) {
                    baseRig.getConnector().disconnect();
                }
            }
        }
        GeneralVariables.controlMode = ControlMode.CAT;//network control mode
        RadioLinkLocks.hold(application);
        FlexConnector flexConnector = new FlexConnector(context, flexRadio, GeneralVariables.controlMode);
        flexConnector.setOnWaveDataReceived(new FlexConnector.OnWaveDataReceived() {
            @Override
            public void OnDataReceived(int bufferLen, float[] buffer) {
                receiveNetworkAudio(audioGeneration, bufferLen, buffer);
            }
        });
        flexConnector.connect();
        connectRig();
        if (!networkRigReady(flexConnector)) return;

        baseRig.setOnRigStateChanged(onRigStateChanged);
        baseRig.setConnector(flexConnector);
//
        new Handler().postDelayed(new Runnable() {//connecting takes time; wait 2 s before setting the frequency
            @Override
            public void run() {
                if (baseRig != null) baseRig.readFreqFromRig();
            }
        }, 3000);
    }

    /**
     * Connect to a Xiegu radio
     *
     * @param context   context
     * @param xieguRadio X6100Radio object
     */
    public void connectXieguRadioRig(Context context, X6100Radio xieguRadio) {
        disconnectRig();
        long audioGeneration = networkAudioGeneration.get();
        GeneralVariables.controlMode = ControlMode.CAT;//network control mode
        X6100Connector xieguConnector = new X6100Connector(context, xieguRadio, GeneralVariables.controlMode);
        xieguConnector.setOnWaveDataReceived(new X6100Connector.OnWaveDataReceived() {
            @Override
            public void OnDataReceived(int bufferLen, float[] buffer) {
                //Log.e(TAG,String.format("data len:%d",bufferLen));
                receiveNetworkAudio(audioGeneration, bufferLen, buffer);
            }
        });


        xieguConnector.connect();
        connectRig();
        if (!networkRigReady(xieguConnector)) return;
        xieguConnector.setBaseRig(baseRig);
        //receive data from the rig
        xieguRadio.setOnReceiveDataListener(new X6100Radio.OnReceiveDataListener() {
            @Override
            public void onDataReceive(byte[] data) {
                baseRig.onReceiveData(data);
            }
        });


        baseRig.setOnRigStateChanged(onRigStateChanged);
        baseRig.setConnector(xieguConnector);

        new Handler().postDelayed(new Runnable() {//connecting takes time; wait 2 s before setting the frequency
            @Override
            public void run() {
                if (baseRig != null) baseRig.readFreqFromRig();
            }
        }, 3000);
    }


    /**
     * Create the rig model matching the instruction set
     */
    /** connectRig() only builds network rigs for Icom, Flex and X6100 instruction sets. */
    private boolean networkRigReady(BaseRigConnector connector) {
        if (baseRig != null) return true;
        connector.disconnect();
        ToastMessage.show("Select an Icom, Flex or Xiegu X6100 radio model for network connections");
        return false;
    }

    public void connectRig() {
		LogExt.d(TAG, "###   connectRig(): called");
        baseRig = null;
        //pick the rig type: ICOM, YAESU 2, YAESU 3

        if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
            switch (GeneralVariables.instructionSet) {
                case InstructionSet.ICOM:
                case InstructionSet.ICOM_756:
                    baseRig = new IcomRig(GeneralVariables.civAddress,
                            GeneralVariables.instructionSet == InstructionSet.ICOM);
                    break;
                case InstructionSet.FLEX_NETWORK:
                    baseRig = new FlexNetworkRig();
                    break;
                case InstructionSet.XIEGU_6100_FT8CNS:
                    baseRig = new XieGu6100NetRig(GeneralVariables.civAddress);
                    break;
                case InstructionSet.XIEGU_6100:
                    baseRig = new XieGu6100Rig(GeneralVariables.civAddress);
                    break;
                default:
                    break;
            }
        }

        if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG
                || (GeneralVariables.instructionSet == InstructionSet.FLEX_NETWORK)
                || ((GeneralVariables.instructionSet == InstructionSet.ICOM
                || GeneralVariables.instructionSet==InstructionSet.XIEGU_6100
                || GeneralVariables.instructionSet==InstructionSet.XIEGU_6100_FT8CNS)
                && GeneralVariables.connectMode == ConnectMode.NETWORK)) {
            hamRecorder.setDataFromLan();
        } else {
            hamRecorder.setDataFromMic();
        }

        mutableIsFlexRadio.postValue(GeneralVariables.instructionSet == InstructionSet.FLEX_NETWORK);
        mutableIsXieguRadio.postValue(GeneralVariables.instructionSet == InstructionSet.XIEGU_6100_FT8CNS);

    }


    /**
     * Whether the rig is connected. Not connected if rigBaseClass isn't created or the serial port failed to connect
     *
     * @return true if connected
     */
    public boolean isRigConnected() {
        if (baseRig == null) {
			LogExt.d(TAG, "#### baseRig == null" );
            return false;
        } else {
			LogExt.d(TAG, "baseRig.isConnected:" + baseRig.isConnected());
            return baseRig.isConnected();
        }
    }

    /**
     * Get the serial device list
     */
    public void getUsbDevice() {
        //serialPorts =
        //        CableSerialPort.listSerialPorts( getContext() );
        //mutableSerialPorts.postValue(serialPorts);
		//BV6LC
		try {
			//serialPorts = CableSerialPort.listSerialPorts(getContext());
			//mutableSerialPorts.postValue(serialPorts);
			ArrayList<CableSerialPort.SerialPort> ports = CableSerialPort.listSerialPorts(getContext());
			//mutableSerialPorts.postValue(ports);
			mutableSerialPorts.setValue(ports); 

		} catch (Exception e) {
			Log.e(TAG, "Error getting serial ports: " + e.getMessage());
			mutableSerialPorts.postValue(new ArrayList<>()); // post an empty list so the UI doesn't break
		}
		
		
		
    }


    public void startSco() {
        AudioManager audioManager = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return;
        if (!audioManager.isBluetoothScoAvailableOffCall()) {
            //Bluetooth device doesn't support recording
            ToastMessage.show(getStringFromResource(R.string.does_not_support_recording));
            return;
        }
        audioManager.setBluetoothScoOn(true);
        audioManager.startBluetoothSco();//71 ms
        audioManager.setSpeakerphoneOn(false);//enter headset mode
    }

    public void stopSco() {
        AudioManager audioManager = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return;
        if (audioManager.isBluetoothScoOn()) {
            audioManager.setBluetoothScoOn(false);
            audioManager.stopBluetoothSco();
            audioManager.setSpeakerphoneOn(true);//leave headset mode
        }

    }


    public void setBlueToothOn() {
        AudioManager audioManager = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
		if(BT2isConnecting){
			return;
		}
		else{
			BT2isConnecting=true;
		}
        if (audioManager == null)
		{
			BT2isConnecting=false;
			return;
		}
        if (!audioManager.isBluetoothScoAvailableOffCall()) {
            //Bluetooth device doesn't support recording
            ToastMessage.show(getStringFromResource(R.string.does_not_support_recording));
        }

        /*
        Music playback uses MODE_NORMAL; for the loudspeaker just call audioManager.setSpeakerphoneOn(true).
        For headset or earpiece, first set MODE_IN_CALL (before 3.0) or MODE_IN_COMMUNICATION (3.0+).
         */
		/*
        audioManager.setMode(AudioManager.MODE_NORMAL);//178 ms
        audioManager.setBluetoothScoOn(true);
        audioManager.stopBluetoothSco();
        audioManager.startBluetoothSco();//71 ms
        audioManager.setSpeakerphoneOn(false);//enter headset mode
		*/
		// set call mode to prepare audio for Bluetooth SCO
		//audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
		audioManager.setMode(AudioManager.MODE_NORMAL);
		// stop any Bluetooth SCO already running
		audioManager.stopBluetoothSco();
		audioManager.setBluetoothScoOn(true);  // enable SCO
		audioManager.startBluetoothSco();      // start the SCO connection
		// delay the rest via Handler
		new Handler().postDelayed(() -> {
			// after the delay, turn the speaker off (headset mode)
			audioManager.setSpeakerphoneOn(false);
			// other operations as needed
		}, 500); // 500 ms delay
		// make sure the speaker is off (headset mode)
        //audioManager.setSpeakerphoneOn(false);
		
        //entered Bluetooth headset mode
        if(isBTConnected()) {
			ToastMessage.show(getStringFromResource(R.string.bluetooth_headset_mode));
		}
		
		GeneralVariables.btListen = true;
		BT2isConnecting=false;
    }

    public void setBlueToothOff() {
		//ToastMessage.show("Broken BT");
		GeneralVariables.btListen = false;
		if (BTisDisConnecting)
			return;
		BTisDisConnecting=true;
        AudioManager audioManager = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) {
			BTisDisConnecting=false;
			return;
		}
		// stop Bluetooth SCO
		if (audioManager.isBluetoothScoOn()) { //stop Bluetooth SCO audio before switching to normal mode; the order matters or the switch may fail
			audioManager.stopBluetoothSco();
			audioManager.setBluetoothScoOn(false);
		}
		// switch to normal mode
		//audioManager.setMode(AudioManager.MODE_NORMAL);
		//audioManager.setSpeakerphoneOn(true); // re-enable the phone speaker //leave headset mode
		// delay via Handler so SCO fully stops
		new Handler().postDelayed(() -> {
			// back to normal mode
			audioManager.setMode(AudioManager.MODE_NORMAL);
		}, 5000); // 5 s delay
				new Handler().postDelayed(() -> {
			// back to normal mode
			audioManager.setSpeakerphoneOn(true); // re-enable the phone speaker, leaving headset mode
		}, 5000); // 5 s delay

        //left Bluetooth headset mode
		if(GeneralVariables.controlMode == ControlMode.CAT && GeneralVariables.connectMode==ConnectMode.BLUE_TOOTH) // only shown in Bluetooth mode
			ToastMessage.show(getStringFromResource(R.string.bluetooth_Headset_mode_cancelled));
		//GeneralVariables.btListen = false;
		BTisDisConnecting=false;
    }


    /**
     * Whether Bluetooth is connected
     *
     * @return true if connected
     */
    @SuppressLint("MissingPermission")
    public boolean isBTConnected() {
        BluetoothAdapter blueAdapter = BluetoothAdapter.getDefaultAdapter();
        if (blueAdapter == null) return false;

        //Bluetooth headset with voice in/out
        int headset = blueAdapter.getProfileConnectionState(BluetoothProfile.HEADSET);
        int a2dp = blueAdapter.getProfileConnectionState(BluetoothProfile.A2DP);
        return headset == BluetoothAdapter.STATE_CONNECTED || a2dp == BluetoothAdapter.STATE_CONNECTED;
    }

    private static class GetQTHRunnable implements Runnable {
        MainViewModel mainViewModel;
        ArrayList<Ft8Message> messages;

        public GetQTHRunnable(MainViewModel mainViewModel) {
            this.mainViewModel = mainViewModel;
        }


        @Override
        public void run() {
            CallsignDatabase.getMessagesLocation(
                    GeneralVariables.callsignDatabase.getDb(), messages);
            mainViewModel.mutableFt8MessageList.postValue(mainViewModel.ft8Messages);
        }
    }

	
	
	/**
    * Set the rig clock BV6LC
    */
    public void setRigTime(String timeStr) { // 135532 13:55:32
        if (!isRigConnected()) {
			//ToastMessage.show("!isRigConnected");
            return;
        }

        //set USB first, then the frequency
        //baseRig.setUsbModeToRig();//set USB

        //send the second command after 1 s to keep the Xiegu X6100 from disconnecting
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {

                baseRig.setTimeToRig(timeStr);//set the rig clock
                //baseRig.setFreqToRig();
            }
        }, 800);
    }
	
	
	/**
	 * Waits for the keying task until the slot's latest start (plus a little): a stalled CAT link
	 * must not hold the transmit thread. A task still queued then does not key, as its own check
	 * fails; one stuck mid-key is followed by the unkey the caller queues on failure.
	 */
	private static void awaitPtt(java.util.concurrent.Future<?> task, FT8TransmitSignal tx) {
		long deadline = android.os.SystemClock.elapsedRealtime() + (tx == null ? 3000 : tx.msUntilLatestStart() + 500);
		boolean interrupted = false;
		try {
			while (true) {
				long left = deadline - android.os.SystemClock.elapsedRealtime();
				try {
					task.get(Math.max(1, left), java.util.concurrent.TimeUnit.MILLISECONDS);
					return;
				} catch (java.util.concurrent.TimeoutException e) {
					throw new IllegalStateException("Radio did not key in time; CAT is not answering");
				} catch (InterruptedException e) {
					interrupted = true;
				} catch (java.util.concurrent.ExecutionException e) {
					Throwable cause = e.getCause();
					if (cause instanceof RuntimeException) throw (RuntimeException) cause;
					if (cause instanceof Error) throw (Error) cause;
					throw new IllegalStateException(cause);
				}
			}
		} finally {
			if (interrupted) Thread.currentThread().interrupt();
		}
	}

	//BV6LC 
	
	protected void onCleared() {
        cleared = true;
        radioCommands.shutdownNow();
        super.onCleared();
        if (ft8TransmitSignal != null) {
            ft8TransmitSignal.setActivated(false);
            ft8TransmitSignal.mutableIsTransmitting.removeObserver(transmittingObserver);
        }
        // Let the queued unkey reach the radio before the connection closes; later unkeys run inline.
        pttExecutor.shutdown();
        try { pttExecutor.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        disconnectRig();
        if (spectrumListener != null) spectrumListener.close();
        if (hamRecorder != null) hamRecorder.stopRecord();
        getApplication().stopService(new android.content.Intent(getApplication(), FT8ForegroundService.class));
		//1. stop the decode listener so afterDecode() no longer fires
		if (ft8SignalListener != null) {
			ft8SignalListener.close();
		}
		// Stop the transmit slot timer so a cleared view model can't key the radio
		if (ft8TransmitSignal != null) {
			ft8TransmitSignal.dispose();
			ft8TransmitSignal = null;
		}
		getQTHThreadPool.shutdown();
		sendWaveDataThreadPool.shutdown();
		// stop UtcTimer; it cancels all Timer/TimerTask and ExecutorService internally
		if (UiUtcClockTimer != null) {
			UiUtcClockTimer.stop();
			UiUtcClockTimer = null;
		}
		
		if (httpServer != null) {
			httpServer.stop();       // stop the NanoHTTPD listener thread
			httpServer = null;       // drop the reference
		}

	}
	
	public void syncTimeWithGpsOrNetwork(Context context, Activity activity, Runnable onSuccess, Consumer<String> onError) {
		// check location permission
		if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
				!= PackageManager.PERMISSION_GRANTED) {
			ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
		}

		LocationManager locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
		boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);

		AtomicBoolean finished = new AtomicBoolean(false);
		DatagramSocket[] udpSocketRef = { null };
		LocationListener[] gpsListenerRef = { null };

		// -- NTP fallback: runs on GPS timeout or when both fail --
		final Runnable fallbackToNtp = () -> {
			if (!finished.compareAndSet(false, true)) return;
			DatagramSocket s = udpSocketRef[0];
			if (s != null && !s.isClosed()) s.close();
			ToastMessage.show("GPS Timeout.." + GeneralVariables.getStringFromResource(R.string.using_network_time_sync));
			final int offsetBefore = UtcTimer.total_delay;
			UtcTimer.syncTime(new UtcTimer.AfterSyncTime() {
				@Override
				public void doAfterSyncTimer(int secTime) {
					// Restart only when this sync moved the clock, not on every sync of an offset phone.
					restartAllTimersIfNeeded(secTime - offsetBefore);
					showTimeSyncToast(secTime);
					setRigTime(UtcTimer.getGPSTimeStr());
					onSuccess.run();
				}
				@Override
				public void syncFailed(IOException e) {
					ToastMessage.show(e.getMessage());
					onError.accept(e.getMessage());
				}
			});
		};

		ToastMessage.show(GeneralVariables.getStringFromResource(R.string.using_gps_time_sync));

		// 1) UDP GPRMC: always a 3 s timeout, racing Android GPS
		udpSocketRef[0] = GprmcUdpReceiver.receiveOnce(10100, 3000, new GprmcUdpReceiver.Callback() {
			@Override
			public void onSuccess(long gpsTimeMs, double lat, double lng) {
				if (!finished.compareAndSet(false, true)) return;
				handler.removeCallbacks(fallbackToNtp);
				// cancel Android GPS (must be on the main thread)
				new Handler(Looper.getMainLooper()).post(() -> {
					LocationListener gpsListener = gpsListenerRef[0];
					if (gpsListener != null) locationManager.removeUpdates(gpsListener);
				});
				int trueDelay = (int)(gpsTimeMs - System.currentTimeMillis());
				SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss");
				ToastMessage.show("GPRMC UTC Time: " + sdf.format(new Date(gpsTimeMs)));
				applyGpsSyncResult(trueDelay, lat, lng, onSuccess);
			}

			@Override
			public void onFailed(String reason) {
				if ("Cancelled".equals(reason)) return; // cancelled by GPS, normal exit
				// without GPS, a UDP failure goes straight to NTP; with GPS, the GPS handler timeout decides
				if (!gpsEnabled) fallbackToNtp.run();
			}
		});

		// 2) Android GPS: starts alongside UDP, only when GPS is available
		if (gpsEnabled) {
			LocationListener listener = new LocationListener() {
				@Override
				public void onLocationChanged(@NonNull Location location) {
					long gpsTime1 = getAccurateGpsUtcTime(location);
					if (gpsTime1 <= 0) { fallbackToNtp.run(); return; }
					if (!finished.compareAndSet(false, true)) return;
					handler.removeCallbacks(fallbackToNtp);
					locationManager.removeUpdates(this);
					// cancel the UDP socket
					DatagramSocket s = udpSocketRef[0];
					if (s != null && !s.isClosed()) s.close();

					int trueDelay = (int)(gpsTime1 - System.currentTimeMillis());
					double lat = location.getLatitude();
					double lng = location.getLongitude();

					// show the GPS time toast (original format)
					SimpleDateFormat sdf    = new SimpleDateFormat("HH:mm:ss");
					SimpleDateFormat sdfQmx = new SimpleDateFormat("HHmmss");
					Date date = new Date(location.getTime());
					ToastMessage.show("GPS UTC Time: " + sdf.format(date));
					setRigTime(sdfQmx.format(date));

					applyGpsSyncResult(trueDelay, lat, lng, onSuccess);
				}

				@Override
				public void onStatusChanged(String provider, int status, Bundle extras) {
					// deprecated since Android 8; kept to avoid AbstractMethodError
				}
			};
			gpsListenerRef[0] = listener;
			locationManager.requestSingleUpdate(LocationManager.GPS_PROVIDER, listener, Looper.getMainLooper());
			handler.postDelayed(fallbackToNtp, 10_000);
		}
	}

	/**
	 * Apply a GPS/GPRMC time sync result: update UtcTimer and the grid, show the offset toast.
	 * Callable from any thread (toast/LiveData are thread-safe).
	 */
	private void applyGpsSyncResult(int trueDelay, double lat, double lng, Runnable onSuccess) {
		UtcTimer.setTotalDelay(trueDelay);
		int slotMs = GeneralVariables.isFT4
				? FT8Common.FT4_SLOT_TIME_MILLISECOND
				: FT8Common.FT8_SLOT_TIME_MILLISECOND;
		UtcTimer.ChgsyncTime(trueDelay % slotMs);

		// update the grid if the position is valid
		if (lat != 0.0 || lng != 0.0) {
			String grid = MaidenheadGrid.getGridSquare(new LatLng(lat, lng));
			if (!grid.isEmpty()) {
				GeneralVariables.setMyMaidenheadGrid(grid);
				databaseOpr.writeConfig("grid", grid, null);
			}
		}

		showTimeSyncToast(trueDelay);
		onSuccess.run();
	}

	/** Show the time sync offset toast (fast / slow / accurate) */
	private void showTimeSyncToast(int offsetMs) {
		if (offsetMs > 100) {
			ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.utc_time_sync_delay_slow), offsetMs));
			notifyUtcOffsetUpdated(offsetMs);
		} else if (offsetMs < -100) {
			ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.utc_time_sync_delay_faster), -offsetMs));
			notifyUtcOffsetUpdated(offsetMs);
		} else {
			ToastMessage.show(GeneralVariables.getStringFromResource(R.string.config_clock_is_accurate));
		}
	}

	
	
	/**
	 * Estimate the precise current UTC time from the GPS fix plus the monotonic clock,
	 * good enough for FT8 / FT4 slot alignment
	 *
	 * @return UTC millis, or -1 if unavailable
	 */
	public static long getAccurateGpsUtcTime(Location location) {
		if (location == null) return -1;

		// elapsedRealtimeNanos needs API 17+
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1) {
			return -1;
		}

	    long gpsFixUtcMillis = location.getTime(); // true GPS UTC
		long gpsFixElapsedNanos = location.getElapsedRealtimeNanos();
		long nowElapsedNanos = SystemClock.elapsedRealtimeNanos();

		long deltaMillis =
				(nowElapsedNanos - gpsFixElapsedNanos) / 1_000_000L;

		return gpsFixUtcMillis + deltaMillis;
	}
	
	
	public void restartAllTimersIfNeeded(int offsetMs) {
		// threshold so small jitter doesn't keep restarting
		if (Math.abs(offsetMs) < 200) {
			LogExt.i("MainViewModel", "⏱ offset " + offsetMs + "ms, skipping timer restart");
			return;
		}

		LogExt.d("MainViewModel", "🔄 offset=" + offsetMs + "ms, restarting all timers");

		handler.post(() -> {
			if (ft8SignalListener != null) {
				ft8SignalListener.restartTimer();
			}
			if (ft8TransmitSignal != null) {
				ft8TransmitSignal.restartTimer();
			}
		});
				
		
		
	}
	
	
	public void notifyConfigLoaded() {
		LogExt.d("MainViewModel", "notifyConfigLoaded()");
		LogExt.d("BOOT", "notifyConfigLoaded() CALLED");
		
		
		
		configIsLoaded = true;
		
		
		/*if (!Boolean.TRUE.equals(coreInitialized.getValue())) {
			LogExt.i("BOOT", "core not ready, delay notifyConfigLoaded");
			return;
		}*/
		
		tryStartAudioPipeline();
		isReady.postValue(true); // really ready now
	}
		
	
	
}
