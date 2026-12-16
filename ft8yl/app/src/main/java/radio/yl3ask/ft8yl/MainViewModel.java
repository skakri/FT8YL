package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;
import radio.yl3ask.ft8yl.digibrig.HamlibModels;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;

import radio.yl3ask.ft8yl.radio.RadioController;
/**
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
import kotlinx.coroutines.flow.FlowKt;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;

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
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.database.OnAfterQueryFollowCallsigns;
import radio.yl3ask.ft8yl.database.OperationBand;
import radio.yl3ask.ft8yl.database.OnAfterQueryConfig;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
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
import radio.yl3ask.ft8yl.rigs.HamlibLocalRig;
import radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.rigs.NetworkRoute;
import radio.yl3ask.ft8yl.rigs.OnRigStateChanged;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;
import radio.yl3ask.ft8yl.timer.OnUtcTimer;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ToastMessage;
import radio.yl3ask.ft8yl.wave.HamRecorder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.log.PskSpotter;

import android.app.Application;
import androidx.lifecycle.AndroidViewModel;
import androidx.annotation.NonNull;

import java.util.function.Consumer;

import android.content.Context;
import androidx.core.app.ActivityCompat;
import android.content.pm.PackageManager;
import java.util.Locale;

import android.app.Activity;

import android.os.Looper;

import android.os.Build;


//public class MainViewModel extends ViewModel {
//public class MainViewModel extends AndroidViewModel {	
//public class MainViewModel {
public class MainViewModel extends AndroidViewModel {	
	/* 0817 private static MainViewModel instance = null;
	*/
	
	// Startup and readiness transitions are confined to the main thread.
    private final MutableLiveData<Boolean> ready = new MutableLiveData<>(false);
    public final LiveData<Boolean> coreInitialized = ready;
    // A replacement session must wait for the previous radio and HTTP port to close.
    private static final ExecutorService sessionCleanup =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "radio-session-cleanup"));
    private boolean startupRequested;
    private boolean needsStationSetup;
    private volatile boolean cleared;

    @androidx.annotation.MainThread
    void startAfterPermission() {
        if (startupRequested || cleared) return;
        startupRequested = true;
        sessionCleanup.execute(() -> handler.post(this::loadConfiguration));
    }

    private void loadConfiguration() {
        if (cleared) return;
        databaseOpr.getQslDxccToMap();
        databaseOpr.getAllConfigParameter(new OnAfterQueryConfig() {
            @Override public void doOnBeforeQueryConfig(String key) {}

            @Override public void doOnAfterQueryConfig(String key, String value) {
                if (cleared) return;
                String grid = MaidenheadGrid.getMyMaidenheadGrid(application,
                        GeneralVariables.gpsPrecision * 2 + 4);
                handler.post(() -> finishStartup(grid));
            }
        });
        new DatabaseOpr.GetCallsignMapGrid(databaseOpr.getDb()).execute();
        getFollowCallsignsFromDataBase();
        if (GeneralVariables.callsignDatabase == null) {
            GeneralVariables.callsignDatabase = CallsignDatabase.getInstance(application, null, 1);
        }
    }

    private void finishStartup(String grid) {
        if (cleared) return;
        if (!grid.isEmpty()) {
            GeneralVariables.setMyMaidenheadGrid(grid);
            databaseOpr.writeConfig("grid", grid, null);
        }
        // The database can return the frequency before the saved FT4/FT8 mode.
        bands.reload(GeneralVariables.isFT4, GeneralVariables.band);
        needsStationSetup = GeneralVariables.getMyMaidenheadGrid().isEmpty()
                || GeneralVariables.myCallsign.isEmpty();
        pskSpotter.setEnabled(AppContext.settings().getCurrent().pskReporter);
        initAll();
        ready.setValue(true);
    }

    boolean consumeStationSetupRequest() {
        boolean pending = needsStationSetup;
        needsStationSetup = false;
        return pending;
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
		mutableIsDecodingWriter.postValue(false);
		mutableIsFlexRadioWriter.setValue(false);
		mutableFt8MessageListWriter.setValue(decodes.snapshot());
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

	
    private final PskSpotter pskSpotter = new PskSpotter();

    /** The one switch for PSK Reporter: the saved setting and this session's spotter change together. */
    public void setPskReporting(boolean enabled) {
        AppContext.settings().setPskReporter(enabled);
        pskSpotter.setEnabled(enabled);
    }

    //public int decoded_counter = 0;//total decoded count
    /** Committed decode batches and sent rows; the early rows and the on-air row stay separate. */
    public final MessageHistory decodes = new MessageHistory(GeneralVariables.MESSAGE_COUNT);
    /** The Calling list: messages that involve us or a followed station. */
    public final MessageHistory calling = new MessageHistory(GeneralVariables.MESSAGE_COUNT);
    /** Calling, reply and TX enable commands for every screen. */
    public final CallingCommands calls = new CallingCommands(
            () -> this.cleared ? null : this.ft8TransmitSignal, calling, this::addToCalling);
    private ArrayList<Ft8Message> earlyFt8Messages = new ArrayList<>();
    private final MutableLiveData<Boolean> earlyFt8RowsChanged = new MutableLiveData<>();

    /**
     * Our transmission while on air, shown as the last row of the Decode and Calling lists.
     * When it ends it moves into both lists as a "Sent" row. Null when not transmitting.
     */
    private final MutableLiveData<Ft8Message> transmitRowWriter = new MutableLiveData<>();
    public final LiveData<Ft8Message> transmitRow = transmitRowWriter;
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
        transmitRowWriter.setValue(row);
        // ponytail: fixed safety net in case the end of transmission is never reported
        long slotMs = GeneralVariables.isFT4 ? 7500 : 15000;
        handler.postDelayed(() -> { if (transmitRow.getValue() == row) finishTransmitRow(); }, slotMs + 2000);
    }

    /** The transmission ended: keep it in its slot in both lists as a sent record. */
    private void finishTransmitRow() {
        Ft8Message row = transmitRow.getValue();
        if (row == null || row.transmitDoneAt != 0) return;
        row.transmitDoneAt = android.os.SystemClock.elapsedRealtime();
        decodes.add(row);
        calling.add(row);
        transmitRowWriter.setValue(null);
        mutableFt8MessageListWriter.setValue(decodes.snapshot());
        mutableTransmitMessagesCountWriter.setValue(1);
    }

    public LiveData<Boolean> getEarlyFt8RowsChanged() {
        return earlyFt8RowsChanged;
    }

    public ArrayList<Ft8Message> getDecodeDisplayMessages() {
        synchronized (decodes) {
            ArrayList<Ft8Message> rows = decodes.snapshot();
            rows.addAll(earlyFt8Messages);
            return rows;
        }
    }

    public UtcTimer UiUtcClockTimer;//timer that triggers synchronized actions


    //public CallsignDatabase callsignDatabase = null;//callsign info database
    public DatabaseOpr databaseOpr;//database for config and related data


    private final MutableLiveData<Integer> mutable_Decoded_CounterWriter = new MutableLiveData<>();//total decoded count


    public final LiveData<Integer> mutable_Decoded_Counter = mutable_Decoded_CounterWriter;
    public int currentDecodeCount = 0;//count decoded this time
    private final MutableLiveData<ArrayList<Ft8Message>> mutableFt8MessageListWriter = new MutableLiveData<>();//message list
    public final LiveData<ArrayList<Ft8Message>> mutableFt8MessageList = mutableFt8MessageListWriter;
    private final MutableLiveData<Long> timerSecWriter = new MutableLiveData<>();//current UTC time; update rate set by UtcTimer, about 100 ms when idle
    public final LiveData<Long> timerSec = timerSecWriter;
    private final MutableLiveData<Boolean> mutableIsRecordingWriter = new MutableLiveData<>();//recording
    public final LiveData<Boolean> mutableIsRecording = mutableIsRecordingWriter;
    private final MutableLiveData<Float> mutableTimerOffsetWriter = new MutableLiveData<>();//time offset of this slot
    public final LiveData<Float> mutableTimerOffset = mutableTimerOffsetWriter;
    private final MutableLiveData<Boolean> mutableIsDecodingWriter = new MutableLiveData<>();//triggers marking in the spectrum view
    public final LiveData<Boolean> mutableIsDecoding = mutableIsDecodingWriter;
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

    private final MutableLiveData<Boolean> mutableIsFlexRadioWriter = new MutableLiveData<>();//is a Flex radio

    public final LiveData<Boolean> mutableIsFlexRadio = mutableIsFlexRadioWriter;

    private final QthLookup qth = new QthLookup(GeneralVariables.MESSAGE_COUNT,
            rows -> CallsignDatabase.getMessagesLocation(GeneralVariables.callsignDatabase.getDb(), rows),
            handler::post, () -> mutableFt8MessageListWriter.setValue(decodes.snapshot()));
    /** Radio PTT I/O runs here in order: off the main thread, and a key can't overtake a pending unkey. */
	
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
    public volatile FT8TransmitSignal ft8TransmitSignal; // Available until the session finishes disconnecting.
    /** This session's transmitter for workers and views; null once the session is cleared. */
    public final java.util.function.Supplier<FT8TransmitSignal> transmitter = () -> cleared ? null : ft8TransmitSignal;

    /** Null-safe: the signal is cleared with the ViewModel while observers may still run. */
    public boolean isTransmitAudioActive() {
        FT8TransmitSignal signal = ft8TransmitSignal;
        return signal != null && signal.isTransmitAudioActive();
    }
    public SpectrumListener spectrumListener;//draws the spectrum
    public boolean markMessage = true;//mark messages toggle

    //rig control method
    /** The band rows and the selected one; views render it, only requestReceiveDial tunes. */
    public final BandSelection bands = new BandSelection(ft4 -> OperationBand.load(getApplication(), ft4));
	private boolean BT2isConnecting = false;  // tracks the current BT connection state
	private boolean BTisDisConnecting = false;  // tracks the current BT connection state

    private SWLQsoList swlQsoList = new SWLQsoList();//SWL QSOs seen, to avoid duplicates
	
	


    private final MutableLiveData<ArrayList<CableSerialPort.SerialPort>> mutableSerialPortsWriter = new MutableLiveData<>();
	
	


    public final LiveData<ArrayList<CableSerialPort.SerialPort>> mutableSerialPorts = mutableSerialPortsWriter;
    private ArrayList<CableSerialPort.SerialPort> serialPorts;//serial port list
    public volatile BaseRig baseRig;//rig
	
    /** One listener per rig. Invalidate it before teardown can call back into the session. */
    final class RigCallbacks implements OnRigStateChanged {
        private final long generation = connectionGeneration.get();
        private final boolean network;

        RigCallbacks() { this(false); }
        RigCallbacks(boolean network) { this.network = network; }

        private void notice(String message) {
            handler.post(() -> {
                if (current() != null) showRigNotice(message);
            });
        }

        @Override public void onMeterWarning(int messageId) {
            notice(getStringFromResource(messageId));
        }

        private BaseRig current() {
            BaseRig rig = baseRig;
            return !cleared && generation == connectionGeneration.get()
                    && rig != null && rig.getOnRigStateChanged() == this ? rig : null;
        }

        @Override public void onDisconnected() {
            if (network) {
                onRunError(getStringFromResource(R.string.disconnect_rig));
                return;
            }
            BaseRig rig = current();
            if (rig == null) return;
            stopListening();
            transmit.forgetNetworkSimplex();
            panel.connectionLost();
            if (GeneralVariables.btListen) {
                GeneralVariables.btListen = false;
                rig.SSE_disConnect(TAG);
                notice(getStringFromResource(R.string.disconnect_rig));
            }
        }

        @Override public void onConnected() {
            BaseRig connectedRig = current();
            if (connectedRig == null) return;
            BaseRigConnector link = connectedRig.getConnector();
            if (link instanceof DigibrigConnector) RadioLinkLocks.hold(application);
            transmit.forgetNetworkSimplex();
            if (connectedRig instanceof HamlibDigibrigRig)
                ((HamlibDigibrigRig) connectedRig).readInitialState();
            if (current() == null) return;
            if (connectedRig instanceof HamlibDigibrigRig || connectedRig instanceof HamlibLocalRig) {
                panel.unconfirmRoute();
                if (link instanceof DigibrigConnector)
                    ((DigibrigConnector) link).setSettings(panel.settingsCheck(() -> current() != null));
                panel.reapplySettings(() -> current() != null);
            }
            refreshRadioPanel();
            connectedRig.SSE_connect(TAG);
            if (current() == null) return;
            if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG) GeneralVariables.btListen = true;
            notice(getStringFromResource(R.string.connected_rig));
        }

        @Override public void onPttChanged(boolean isOn) {
            BaseRig rig = current();
            if (rig != null) rig.SSE_onPttChanged(TAG, isOn);
        }

        @Override public void onFreqChanged(long freq) {
            BaseRig rig = current();
            if (rig == null) return;
            rig.SSE_onFreqChanged(TAG, freq);
            synchronized (dial) {
                if (current() == null) return;
                onOperatingFrequency(freq, true);
                GeneralVariables.btListen = true;
            }
            if (!(rig instanceof HamlibLocalRig) && !(rig instanceof HamlibDigibrigRig))
                refreshRadioPanel();
        }

        @Override public void onRunError(String message) {
            // Recheck ownership on the UI thread. A terminal network failure retires
            // this generation before another channel can report the same loss.
            handler.post(() -> {
                if (current() == null) return;
                if (network) disconnectRig();
                reportRigError(message);
            });
        }
    }

    /** The active activity hosts the snackbar. No screen means no queued notice on resume. */
    void showRigNotice(String message) {
        ToastMessage.show(message);
    }

    private void reportRigError(String message) {
        String description = message == null || message.trim().isEmpty()
                ? getStringFromResource(R.string.disconnect_rig)
                : String.format(getStringFromResource(R.string.radio_communication_error), message);
        LogExt.e(TAG, description);
        showRigNotice(description);
        GeneralVariables.btListen = false;
    }

    //message list for transmitting
    //public MutableLiveData<ArrayList<Ft8Message>> mutableTransmitMessages = new MutableLiveData<>();
    private final MutableLiveData<Integer> mutableTransmitMessagesCountWriter = new MutableLiveData<>(0);
    public final LiveData<Integer> mutableTransmitMessagesCount = mutableTransmitMessagesCountWriter;



    //*********log query state********************
    public ArrayList<QSLCallsignRecord> callsignRecords = new ArrayList<>();
    //public ArrayList<QSLRecordStr> qslRecords=new ArrayList<>();
    //********************************************
    //followed callsigns
    //public ArrayList<String> followCallsign = new ArrayList<>();


    //log management HTTP server
    private  LogHttpServer httpServer;
    private SseServer sseServer;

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
	
	private void initAll() {
        mutableIsDecodingWriter.postValue(false);//decoding state
        //create the recorder
        if (spectrumListener != null) spectrumListener.close();
        hamRecorder = new HamRecorder(null);
		
		
        
		// Select the configured source before starting the recorder.
        if (!hamRecorder.isRunning()) {
            if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
                hamRecorder.setDataFromLan();
            }
            hamRecorder.startRecord();
        }
		
		
		
		//GeneralVariables.sendToSSE(TAG ,":hamRecorder.startRecord();");
		LogExt.d(TAG , "Call hamRecorder.startRecord()");

        mutableIsFlexRadioWriter.setValue(false);

        // timer for the clock display and UTC sync
        UiUtcClockTimer = new UtcTimer(1000, utc -> {
            timerSecWriter.postValue(utc);
            mutableIsRecordingWriter.postValue(hamRecorder.isRunning());
        });
		
		
		//sync time with Microsoft's NTP server
        //UtcTimer.syncTime(null);
		
        UiUtcClockTimer.start();

        mutableFt8MessageListWriter.setValue(decodes.snapshot());

        //create the listener; its callbacks handle decoding, transmitting, adding followed callsigns, etc.
		if (ft8SignalListener != null) {
			ft8SignalListener.close();  // stop the timer
			ft8SignalListener = null;
		}
		
		
        ft8SignalListener = new FT8SignalListener(databaseOpr, transmitter, new OnFt8Listen() {
            @Override
            public void beforeListen(long utc) {
                if (!GeneralVariables.phoneMode) mutableIsDecodingWriter.postValue(true);
            }

            @Override
            public void onEarlyDecode(ArrayList<Ft8Message> messages) {
                if (GeneralVariables.phoneMode && !messages.isEmpty()) return;
                synchronized (decodes) {
                    if (earlyFt8Messages.isEmpty() && messages.isEmpty()) return;
                    for (Ft8Message message : messages) message.isEarlyDecode = true;
                    earlyFt8Messages = messages;
                    if (spectrumListener != null) spectrumListener.setEarlyMessages(messages);
                }
                earlyFt8RowsChanged.postValue(true);
            }

			// after decoding
            @Override
            public void afterDecode(long utc, float offsetSeconds, boolean ft4, long durationMs,
                                    ArrayList<Ft8Message> messages, boolean isDeep) {
                lastDecodeAt = android.os.SystemClock.elapsedRealtime();
                decodeDurationMs.postValue(durationMs);
                if (GeneralVariables.phoneMode) mapDecodes.postValue(new ArrayList<>());
                else if (!wasMapTransmitSlot(utc)) mapDecodes.postValue(new ArrayList<>(messages));
                if (GeneralVariables.phoneMode || messages.isEmpty()) {
                    onEarlyDecode(new ArrayList<>());
                    return;
                }
                for (Ft8Message message : messages) FT8ForegroundService.incomingCall(message);
                long historyGeneration;
                synchronized (decodes) {
                    historyGeneration = qth.generation();
                    earlyFt8Messages.clear();
                    decodes.addAll(messages);
                }
                mutableFt8MessageListWriter.postValue(decodes.snapshot());
                mutableTimerOffsetWriter.postValue(offsetSeconds);//time offset of this decode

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

                if (ft8TransmitSignal != null && ft8TransmitSignal.isActivated()) {
                    int pttDelayMs = GeneralVariables.pttDelay;
                    if (OnFt8Listen.canReply(ft4, durationMs, pttDelayMs)) {
                        ft8TransmitSignal.parseMessages(messages);
                    } else {
                        LogExt.e(TAG, "Too late: " + (durationMs + pttDelayMs));
                    }
                }

                if (isDeep) {
                    currentDecodeCount += messages.size();
                } else {
                    currentDecodeCount = messages.size();
                }

                mutableIsDecodingWriter.postValue(false);//decoding state; triggers marking in the spectrum view


                qth.submit(historyGeneration, messages);

                //this also signals message list changes
                mutable_Decoded_CounterWriter.postValue(
                        currentDecodeCount);//tell the UI the total count

                radio.yl3ask.ft8yl.settings.Settings logSettings = AppContext.settings().getCurrent();
                if (logSettings.saveDecodes) {
                    databaseOpr.writeMessage(messages);//write SWL messages to the database
                }
                //detect SWL QSOs and save them to qsoList in SWLQSOTable
                if (logSettings.saveSwlQsos) {
                    // A copy: swipe-delete can shrink the history while this walks it by index.
                    swlQsoList.findSwlQso(messages, decodes.snapshot(), new SWLQsoList.OnFoundSwlQso() {
                        @Override
                        public void doFound(QSLRecord record) {
                            databaseOpr.addSWL_QSO(record);//save the SWL QSO to the database
                            ToastMessage.show(record.swlQSOInfo());
                        }
                    });
                }
                //extract callsign-to-grid mappings and add them to the table
                getCallsignAndGrid(messages);
                pskSpotter.report(messages, ft4, databaseOpr);
            }
        });

        ft8SignalListener.setOnWaveDataListener((duration, startMonoMs, checkpointMs, onCheckpoint, onDone) -> {
            if (hasReceiveInput())
                hamRecorder.getVoiceData(duration, true, checkpointMs, onCheckpoint, onDone, startMonoMs);
            else LogExt.d(TAG, "No receive audio; slot not captured");
        });

        //spectrum listener
        spectrumListener = new SpectrumListener(hamRecorder, this::hasReceiveInput, transmitter);


        //create the transmitter; callbacks: before TX, after TX, after QSL
        ft8TransmitSignal = new FT8TransmitSignal(databaseOpr, transmit, new OnTransmitSuccess() {//on a successful QSO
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
        // The saved transmit level follows into this transmitter while the session lives.
        if (volumeUpdates != null) volumeUpdates.cancel(null);
        FT8TransmitSignal tx = ft8TransmitSignal;
        volumeUpdates = radio.yl3ask.ft8yl.ui.StateFlows.collect(androidx.lifecycle.ViewModelKt.getViewModelScope(this),
                AppContext.settings().getSettings(), settings -> tx.setVolume(settings.volume));
        ft8TransmitSignal.mutableIsTransmitting.observeForever(transmittingObserver);
	
        // The log web server and its SSE event stream live as long as this session.
        sseServer = new SseServer(SseServer.DEFAULT_PORT);
        GeneralVariables.sseServer = sseServer;
        httpServer = new LogHttpServer(this, LogHttpServer.DEFAULT_PORT);
        try {
            httpServer.start(30000); // 30 s socket read timeout so slow phone-browser uploads aren't cut off (default 5 s)
        } catch (IOException e) {
            LogExt.e(TAG, "http server error:" + e.getMessage());
        }
		
        // A capture at the slot boundary reads transmit state immediately.
        ft8SignalListener.startListen();
		
		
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
		
        ArrayList<Ft8Message> included = new ArrayList<>();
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
                    included.add(msg);
                }
            }
        }
        calling.addAll(included);
        mutableTransmitMessagesCountWriter.postValue(included.size());
    }

    /** Put a message the user acted on into the Calling list. */
    public void addToCalling(Ft8Message message) {
        calling.add(message);
        mutableTransmitMessagesCountWriter.postValue(1);
    }

    /**
     * Clear the transmit message list
     */
    public void clearTransmittingMessage() {
        calling.clear();
        mutableTransmitMessagesCountWriter.postValue(0);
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
        synchronized (decodes) {
            earlyFt8Messages.clear();
            qth.clear();
            decodes.clear();
            if (spectrumListener != null) spectrumListener.setEarlyMessages(earlyFt8Messages);
        }
        mutable_Decoded_CounterWriter.postValue(0);
        mutableFt8MessageListWriter.postValue(new ArrayList<>());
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
    private final MutableLiveData<Boolean> phoneModeWriter = new MutableLiveData<>(GeneralVariables.phoneMode);
    public final LiveData<Boolean> phoneMode = phoneModeWriter;
    private final MutableLiveData<Boolean> listeningWriter = new MutableLiveData<>(false);
    public final LiveData<Boolean> listening = listeningWriter;
    private final radio.yl3ask.ft8yl.wave.ReceiveMonitor receiveMonitor =
            new radio.yl3ask.ft8yl.wave.ReceiveMonitor();
    private volatile BaseRig monitoredRig;
    private final java.util.concurrent.atomic.AtomicLong connectionGeneration =
            new java.util.concurrent.atomic.AtomicLong();

    public void setOperatingMode(boolean phone, boolean ft4) {
        if (ft8TransmitSignal == null || isTransmitAudioActive()) return;
        boolean changed = phone != GeneralVariables.phoneMode;
        ft8TransmitSignal.setActivated(false);
        GeneralVariables.phoneMode = phone;
        GeneralVariables.receiveContext.incrementAndGet();
        phoneModeWriter.setValue(phone);
        DigibrigConnector link = receiveDigibrig();
        if (changed && link != null) link.setReceiveRate(phone ? 48000 : digitalReceiveRate());
        if (phone) {
            ft8SignalListener.stopListen();
            mutableIsDecodingWriter.postValue(false);
        } else {
            stopListening();
            if (ft4 != GeneralVariables.isFT4) {
                databaseOpr.writeConfig("ft4ft8Mode", ft4 ? "0" : "1", null);
                // FT4 has its own dial frequencies.
                bands.reload(ft4, GeneralVariables.band);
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

    final ListeningTimeout listeningTimeout = new ListeningTimeout();

    public boolean keepListeningOvernight() { return listeningTimeout.overnight(); }
    public void setKeepListeningOvernight(boolean enabled) {
        listeningTimeout.setOvernight(enabled);
    }

    public int digitalReceiveRate() {
        return application.getSharedPreferences("radio_modes", 0).getInt("digibrig_rx_hz", 12000);
    }

    public void setDigitalReceiveRate(int hz) {
        if (hz != 12000 && hz != 48000) throw new IllegalArgumentException("Invalid audio rate");
        application.getSharedPreferences("radio_modes", 0).edit().putInt("digibrig_rx_hz", hz).apply();
        DigibrigConnector connector = receiveDigibrig();
        if (connector != null && !GeneralVariables.phoneMode) connector.setReceiveRate(hz);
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
        DigibrigConnector link = receiveDigibrig();
        if (link != null) link.setPhoneMonitor(samples -> {
            if (monitoredRig != null && monitoredRig == baseRig && GeneralVariables.phoneMode)
                receiveMonitor.offer(samples.length, samples);
        });
        receiveMonitor.start(link == null ? 12000 : 48000, () -> {
            if (link != null) link.setPhoneMonitor(null);
            monitoredRig = null;
            listeningWriter.postValue(false);
            ToastMessage.show("Could not play radio audio");
        });
        listeningWriter.setValue(true);
    }

    public void stopListening() {
        monitoredRig = null;
        DigibrigConnector link = receiveDigibrig();
        if (link != null) link.setPhoneMonitor(null);
        receiveMonitor.stop();
        listeningWriter.postValue(false);
    }

    private void receiveNetworkAudio(long generation, int count, float[] samples) {
        if (cleared || generation != connectionGeneration.get()) return;
        hamRecorder.doOnWaveDataReceived(count, samples);
        if (monitoredRig != null && monitoredRig == baseRig && GeneralVariables.phoneMode)
            receiveMonitor.offer(count, samples);
    }

    // The radio panel, its CAT queue, split profile, TX policy and settings reapply.
    private final MutableStateFlow<RadioPanelController.RadioPanelState> panelUpdates = StateFlowKt.MutableStateFlow(null);
    public final StateFlow<RadioPanelController.RadioPanelState> radioPanel = FlowKt.asStateFlow(panelUpdates);
    private final MutableStateFlow<RadioPanelController.ReceiveControls> controlUpdates = StateFlowKt.MutableStateFlow(null);
    public final StateFlow<RadioPanelController.ReceiveControls> receiveControls = FlowKt.asStateFlow(controlUpdates);
    private kotlinx.coroutines.Job volumeUpdates;
    final TransmitRadioBridge transmit = new TransmitRadioBridge(new TransmitRadioBridge.Host() {
        @Override public BaseRig rig() { return baseRig; }
        @Override public int controlMode() { return liveControlMode(); }
        @Override public boolean mayKey(Ft8Message message) {
            FT8TransmitSignal tx = ft8TransmitSignal;
            return tx != null && tx.mayKey(message);
        }
        @Override public long msUntilLatestStart() {
            FT8TransmitSignal tx = ft8TransmitSignal;
            return tx == null ? -1 : tx.msUntilLatestStart();
        }
        @Override public void stopTransmitting() {
            FT8TransmitSignal tx = ft8TransmitSignal;
            if (tx != null) tx.setActivated(false);
        }
        @Override public void requireValidated(BaseRig rig) throws java.io.IOException {
            panel.requireValidated(rig == null ? null : new RigLink(rig));
        }
        @Override public void startSco() { MainViewModel.this.startSco(); }
        @Override public void stopSco() { MainViewModel.this.stopSco(); }
        @Override public void communicationMode(boolean on) {
            AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.setMode(on ? AudioManager.MODE_IN_COMMUNICATION : AudioManager.MODE_NORMAL);
        }
    });
    final RadioPanelController panel = new RadioPanelController(new PanelHost());
    private final java.util.concurrent.ScheduledExecutorService radioCommands = panel.commands();

    /** BaseRig as the panel sees it; one instance per connection, so identity marks the connection. */
    private static final class RigLink implements RadioPanelController.Link {
        final BaseRig rig;
        RigLink(BaseRig rig) { this.rig = rig; }
        private radio.yl3ask.ft8yl.digibrig.DigibrigConnector digibrig() {
            return rig.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector
                    ? (radio.yl3ask.ft8yl.digibrig.DigibrigConnector) rig.getConnector() : null;
        }
        @Override public HamlibRig hamlib() throws java.io.IOException {
            if (rig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig) return ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) rig).rig();
            radio.yl3ask.ft8yl.digibrig.DigibrigConnector digibrig = digibrig();
            return digibrig == null ? null : digibrig.hamlibRig();
        }
        @Override public boolean connected() { return rig.isConnected(); }
        @Override public boolean catSettled() {
            radio.yl3ask.ft8yl.digibrig.DigibrigConnector digibrig = digibrig();
            return digibrig == null || digibrig.receiveCatSettled();
        }
        @Override public void invalidatePreparedTransmit() {
            radio.yl3ask.ft8yl.digibrig.DigibrigConnector digibrig = digibrig();
            if (digibrig != null) digibrig.invalidatePreparedTransmit();
        }
        @Override public void setTxPolicy(RadioController.Policy policy) {
            if (rig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig) ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) rig).setTxPolicy(policy);
            radio.yl3ask.ft8yl.digibrig.DigibrigConnector digibrig = digibrig();
            if (digibrig != null) digibrig.setTxPolicy(policy);
        }
        @Override public void logCatTrace() {
            radio.yl3ask.ft8yl.digibrig.DigibrigConnector digibrig = digibrig();
            if (digibrig != null) digibrig.logModeFailureCatTrace();
        }
        @Override public long frequency() { return rig.getFreq(); }
        @Override public void setFrequency(long hz) { rig.setFreq(hz); }
        @Override public boolean tuneNetworkReceive(long hz) { return rig.tuneNetworkReceive(hz); }
    }

    private RigLink link;

    /** The link for the current rig, made once per connection. */
    synchronized RadioPanelController.Link link() {
        BaseRig rig = baseRig;
        if (rig == null) return null;
        if (link == null || link.rig != rig) link = new RigLink(rig);
        return link;
    }

    private final class PanelHost implements RadioPanelController.Host {
        @Override public RadioPanelController.Link link() { return MainViewModel.this.link(); }
        @Override public long connection() { return connectionGeneration.get(); }
        @Override public boolean closed() { return cleared; }
        @Override public boolean transmitting() { return isTransmitAudioActive(); }
        @Override public boolean dialBusy() { return dial.hasWork(); }
        @Override public void invalidateDsp() { if (ft8SignalListener != null) ft8SignalListener.invalidateDsp(); }
        @Override public void reportError(String message) { reportRigError(message); }
        @Override public void notice(String message) { ToastMessage.show(message); }
        @Override public void post(Runnable task) { handler.post(task); }
        @Override public void prestage() { if (ft8TransmitSignal != null) ft8TransmitSignal.prestageDigibrig(); }
        @Override public void publish(RadioPanelController.RadioPanelState state) { panelUpdates.setValue(state); }
        @Override public void publishControls(RadioPanelController.ReceiveControls controls) { controlUpdates.setValue(controls); }
        @Override public android.content.SharedPreferences preferences(String name) { return application.getSharedPreferences(name, 0); }
    }

    public String hardwareReceiveMode(String requested) { return panel.hardwareReceiveMode(requested); }
    public String selectedReceiveMode(String actual) { return panel.selectedReceiveMode(actual); }
    public void requestReceiveMode(String mode) { panel.requestReceiveMode(mode); }
    public void onG90CompatibilityChanged() { panel.onG90CompatibilityChanged(); }
    public void requestReapplySettings() { panel.reapplySettings(() -> true); }
    public void refreshReceiveControls() { panel.refreshReceiveControls(); }
    public void requestReceiveLevel(boolean gain, double value) { panel.requestReceiveLevel(gain, value); }

    // Preserve the dial and frequency. Publishing zero for every TX gesture would
    // conflate all TX changes with the idle state in StateFlow.
    public static final class DialRequest {
        final RadioPanelController.RadioPanelState panel;
        public final boolean tx;
        public final long hz;
        DialRequest(RadioPanelController.RadioPanelState panel, boolean tx, long hz) {
            this.panel = panel;
            this.tx = tx;
            this.hz = hz;
        }
    }

    private final MutableStateFlow<DialRequest> previewUpdates = StateFlowKt.MutableStateFlow(null);
    public final StateFlow<DialRequest> spectrumDialPreview = FlowKt.asStateFlow(previewUpdates);

    public long spectrumTarget(RadioPanelController.RadioPanelState panel, boolean tx, long confirmed) {
        DialRequest preview = dial.preview();
        if (preview == null || panel == null || preview.tx != tx || !panel.sameRoute(preview.panel))
            return confirmed;
        return preview.hz;
    }

    /** Gesture, preview and settle rules live in radio-core; this port does the I/O. */
    private final radio.yl3ask.ft8yl.radio.SpectrumDialController<DialRequest> dial =
            new radio.yl3ask.ft8yl.radio.SpectrumDialController<>(new SpectrumDialPort());

    private final class SpectrumDialPort implements radio.yl3ask.ft8yl.radio.SpectrumDialController.Port<DialRequest> {
        @Override public long now() { return android.os.SystemClock.elapsedRealtime(); }
        @Override public boolean scheduleWork(Runnable task, long delayMs) {
            if (cleared) return true;
            try {
                radioCommands.schedule(task, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS);
                return true;
            } catch (java.util.concurrent.RejectedExecutionException closed) {
                return false;
            }
        }
        @Override public void scheduleSettle(Runnable task, long delayMs) {
            handler.removeCallbacks(task);
            handler.postDelayed(task, delayMs);
        }
        @Override public void cancelSettle(Runnable task) { handler.removeCallbacks(task); }
        @Override public void apply(DialRequest request) throws java.io.IOException { applySpectrumDial(request); }
        // Network commands return before their asynchronous frequency report.
        @Override public boolean awaitingReport(DialRequest preview) {
            return preview.panel.nativeNetwork && preview.panel.connection == connectionGeneration.get()
                    && preview.hz != GeneralVariables.band;
        }
        @Override public void showPreview(DialRequest request) { previewUpdates.setValue(request); }
        @Override public void failed(String message) {
            ToastMessage.show(message);
            bands.finished(bands.getCurrent().generation); // a band request that failed shows the confirmed row
            handler.post(() -> { if (dial.preview() == null) previewUpdates.setValue(null); });
            refreshRadioPanel();
        }
        @Override public void settled(long hz, boolean announce) {
            saveOperatingFrequency(hz);
            if (!announce) return;
            String text = radio.yl3ask.ft8yl.radio.DialFrequency.format(hz) + " MHz";
            ToastMessage.showFrequency(application.getString(R.string.spectrum_rx_tuned, text));
        }
    }

    public void beginSpectrumDialGesture() {
        ToastMessage.clearFrequency();
        dial.beginGesture();
    }

    public void endSpectrumDialGesture() { dial.endGesture(); }

    private void showFrequencyChange(long hz) {
        ToastMessage.show(String.format(getStringFromResource(R.string.current_frequency),
                BaseRigOperation.getFrequencyAllInfo(hz)));
    }

    public void requestSpectrumDial(RadioPanelController.RadioPanelState panel, boolean tx, long hz) {
        if (cleared || hz <= 0 || panel == null || !panel.hasRadio() || (tx && panel.automaticDial())) return;
        dial.request(new DialRequest(panel, tx, hz), Looper.myLooper() == Looper.getMainLooper());
    }

    private void applySpectrumDial(DialRequest request) throws java.io.IOException {
        RadioPanelController.RadioPanelState snapshot = request.panel;
        panel.applyDial(snapshot, request.tx, request.hz, current -> {
            DialRequest latest = dial.takeMatching(candidate -> candidate.tx == request.tx
                    && snapshot.sameSession(candidate.panel) && candidate.panel.radio.sameRoute(current));
            return latest == null ? null : latest.hz;
        });
    }


    public void refreshRadioPanel() { panel.refresh(); }
    public void requestVfoRoute(RadioPanelController.RadioPanelState state, long rx, long tx) { panel.requestVfoRoute(state, rx, tx); }
    public void requestSimplex(RadioPanelController.RadioPanelState state, boolean fake) { panel.requestSimplex(state, fake); }
    public void refreshSplitDial() { panel.refreshSplitDial(); }
    public void requestTransmitDial(long hz) { panel.requestTransmitDial(hz); }
    public void setTxPolicy(RadioPanelController.RadioPanelState state, RadioController.Policy value) { panel.setTxPolicy(state, value); }

    public void confirmNetworkSimplex() {
        if (GeneralVariables.connectMode == ConnectMode.NETWORK && isRigConnected())
            transmit.confirmNetworkSimplex(baseRig);
    }

    public void requestReceiveDial(long hz) {
        if (hz <= 0 || isTransmitAudioActive()) {
            bands.refused();
            return;
        }
        long request = bandRequestGeneration.incrementAndGet();
        long pending = bands.request(hz);
        BaseRig rig = baseRig;
        if ((rig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig
                || rig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig) && isRigConnected()) {
            // The radio reports the dial it took before this ends, so the row shown is the radio's.
            panel.queue(cat -> {
                if (bandRequestGeneration.get() != request) return;
                cat.tuneReceive(hz);
                panel.applyMgmMode(cat);
            }, () -> bands.finished(pending));
        } else if (rig != null && rig.isConnected() && GeneralVariables.connectMode == ConnectMode.NETWORK) {
            // Confirmed through onFreqChanged; a failure ends the request in the dial port.
            requestSpectrumDial(panel.panel(null, new long[0], false, true, link(), null), false, hz);
        } else {
            onOperatingFrequency(hz, false);
            bands.finished(pending);
            setOperationBand();
        }
    }

    /** Called with a frequency the radio confirmed (or chosen offline); only that is restored on the next start. */
    private void onOperatingFrequency(long hz, boolean fromRadio) {
        boolean changed = GeneralVariables.band != hz;
        if (changed) mapDecodes.postValue(new ArrayList<>());
        if (changed && ft8SignalListener != null) ft8SignalListener.invalidateDsp();
        synchronized (dial) {
            GeneralVariables.band = hz;
            bands.confirmed(hz);
            // During a drag the controller saves the dial once tuning settles.
            if (!dial.confirmed(hz, fromRadio)) {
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
            panel.queue(cat -> {
                if (bandRequestGeneration.get() != request) return;
                cat.tuneReceive(requestedFrequency);
                panel.applyMgmMode(cat);
            }, false);
            return;
        }

        Runnable tune = () -> {
            if (bandRequestGeneration.get() != request || baseRig != requestedRig
                    || GeneralVariables.band != requestedFrequency || !isRigConnected()) return;
            requestSpectrumDial(panel.panel(null, new long[0], false, true, link(), null), false, requestedFrequency);
        };
        if (GeneralVariables.phoneMode) { tune.run(); return; }
        requestedRig.setUsbModeToRig();
        // Some rigs require a delay between mode and frequency commands.
        handler.postDelayed(tune, 800);
    }

    public void setCivAddress() {
        if (baseRig != null) {
            baseRig.setCivAddress(GeneralVariables.civAddress);
        }
    }

    /** The saved control mode changed: VOX drops the rig, and a USB rig takes the new PTT line. */
    public void setControlMode() {
        BaseRig rig = baseRig;
        if (rig == null) return;
        if (GeneralVariables.controlMode == ControlMode.VOX) disconnectRig();
        // Bluetooth, network and Digibrig links always key over CAT.
        else if (GeneralVariables.connectMode == ConnectMode.USB_CABLE) rig.setControlMode(GeneralVariables.controlMode);
    }

    /**
     * How the connected rig keys: set by its connection, which may differ from the saved choice in
     * GeneralVariables.controlMode (USB turns VOX into CAT; other links always use CAT).
     */
    int liveControlMode() {
        BaseRig rig = baseRig;
        return rig != null ? rig.getControlMode() : GeneralVariables.controlMode;
    }

	
	
	
	



    /**
     * Connect the rig over USB
     *
     * @param context context
     * @param port    serial port
     */
    public void connectCableRig(Context context, CableSerialPort.SerialPort port) {
        // USB keeps a chosen RTS or DTR PTT line; only VOX becomes CAT.
        int control = GeneralVariables.controlMode == ControlMode.VOX ? ControlMode.CAT : GeneralVariables.controlMode;
        BaseRigConnector connector = connectHamlibLocal(
                "usb/" + port.vendorId + "/" + port.productId + "/" + port.portNum, control, null,
                rig -> new CableConnector(context, port, GeneralVariables.baudRate, control, rig));
        if (connector != null) connector.connect();
    }

    /**
     * The local Hamlib route shared by USB and Bluetooth: stop the old link, attach the transport,
     * then read the radio once the rig reports ready. Returns the transport, or null if refused.
     */
    private BaseRigConnector connectHamlibLocal(String profile, int control, Runnable beforeFirstRead,
            java.util.function.Function<radio.yl3ask.ft8yl.rigs.HamlibLocalRig, BaseRigConnector> transport) {
        if (isTransmitAudioActive()) {
            ToastMessage.show("Wait for transmission to end before connecting a radio");
            return null;
        }
        radio.yl3ask.ft8yl.digibrig.HamlibModels.Model model =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.resolve(application);
        if (model == null) {
            ToastMessage.show("Select a Hamlib radio model in settings");
            return null;
        }
        if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
        disconnectRig();
        radio.yl3ask.ft8yl.rigs.HamlibLocalRig rig = new radio.yl3ask.ft8yl.rigs.HamlibLocalRig(
                model.id, model.usesCivAddress() ? GeneralVariables.civAddress : -1,
                model.toString(), control, new RigCallbacks(),
                ready -> handler.post(() -> {
                    if (cleared || baseRig != ready) return;
                    if (beforeFirstRead != null) beforeFirstRead.run();
                    ready.readFreqFromRig();
                }),
                lost -> handler.post(() -> { if (!cleared && baseRig == lost && ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false); }));
        panel.connected(profile, model);
        rig.setTxPolicy(panel.txPolicy());
        baseRig = rig;
        BaseRigConnector connector = transport.apply(rig);
        rig.attachTransport(connector);
        hamRecorder.setDataFromMic();
        return connector;
    }

	public synchronized void disconnectRig() {
        synchronized (dial) {
            connectionGeneration.incrementAndGet();
            dial.reset();
        }
        GeneralVariables.receiveSpectrum = ReceiveSpectrum.AUDIO;
        GeneralVariables.receiveContext.incrementAndGet();
        stopListening();
        if (baseRig != null) {
            GeneralVariables.btListen = false;
            if (baseRig instanceof HamlibDigibrigRig) {
                lastDecodeAt = 0;
                if (!cleared && ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
            }
        }
        transmit.forgetNetworkSimplex();
        panel.disconnected();
        if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
		LogExt.d(TAG, "### disconnectRig() called");
        // Detach first so late callbacks see no rig, then close the transport even if the rig fails.
        BaseRig old = baseRig;
        baseRig = null;
        try {
            if (old != null) {
                LogExt.d(TAG, "# disconnecting " + old.getClass().getSimpleName());
                try {
                    old.onDisconnecting();
                } catch (RuntimeException e) {
                    LogExt.e(TAG, "### disconnectRig error: " + e.getMessage());
                }
                BaseRigConnector connector = old.getConnector();
                if (connector != null) connector.disconnect();  // CableConnector closes the SerialPort
            }
        } catch (RuntimeException e) {
            LogExt.e(TAG, "### disconnectRig error: " + e.getMessage());
        } finally {
            RadioLinkLocks.release();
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
        // The Bluetooth connector connects once its service is bound.
        connectHamlibLocal("bluetooth/" + device.getAddress(), ControlMode.CAT, this::setBlueToothOn,
                rig -> new BluetoothRigConnector(context, device.getAddress(), ControlMode.CAT));
    }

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
        long generation = connectionGeneration.get();
        GeneralVariables.setConnectMode(ConnectMode.DIGIBRIG);
        panel.connected("digibrig/" + address, model);
        baseRig = new radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig(GeneralVariables.civAddress, model.toString(), transmitter);
        hamRecorder.setDataFromLan();
        mutableIsFlexRadioWriter.postValue(false);
        radio.yl3ask.ft8yl.digibrig.DigibrigConnector connector =
                new radio.yl3ask.ft8yl.digibrig.DigibrigConnector(ControlMode.CAT,
                        address, pairing.certificateDer(), pairing.token(),
                        GeneralVariables.baudRate, model.id,
                        model.usesCivAddress() ? GeneralVariables.civAddress : -1,
                        samples -> {
                            if (!cleared && generation == connectionGeneration.get())
                                hamRecorder.doOnWaveDataReceived(samples.length, samples);
                        },
                        () -> {
                            if (cleared || generation != connectionGeneration.get()) return;
                            try {
                                new radio.yl3ask.ft8yl.digibrig.PairingStore(application).save(address, pairing);
                            } catch (java.io.IOException error) {
                                LogExt.e(TAG, "Could not save Digibrig pairing", error);
                                ToastMessage.show("Connected; Digibrig pairing could not be saved");
                            }
                        }, () -> {
                            if (cleared || generation != connectionGeneration.get()) return;
                            RadioLinkLocks.release();
                            lastDecodeAt = 0;
                            GeneralVariables.receiveContext.incrementAndGet();
                            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
                            if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
                        }, transmitter);
        connector.setTxPolicy(panel.txPolicy());
        connector.setReceiveRate(GeneralVariables.phoneMode ? 48000 : digitalReceiveRate());
        baseRig.setControlMode(ControlMode.CAT);
        baseRig.setOnRigStateChanged(new RigCallbacks());
        baseRig.setConnector(connector);
        LogExt.i(TAG, "Starting Digibrig session");
        connector.connect();
        return true;
    }

    public void connectWifiRig(NetworkRoute route) {
        WifiRig wifiRig = route.login(GeneralVariables.icomIp, GeneralVariables.icomUdpPort,
                GeneralVariables.icomUserName, GeneralVariables.icomPassword);
        long generation = startNetworkConnection();
        //ICOM and Xiegu X6100 currently share the same connector
        IComWifiConnector connector = new IComWifiConnector(ControlMode.CAT, wifiRig);
        connector.setOnWifiDataReceived(new IComWifiConnector.OnWifiDataReceived() {
            @Override public void OnWaveReceived(int bufferLen, float[] buffer) {
                receiveNetworkAudio(generation, bufferLen, buffer);
            }
            @Override public void OnCivReceived(byte[] data) { }
        });
        connectNetwork(route, connector, 1000);
    }

    /** Connect to a FlexRadio found by SmartSDR discovery. */
    public void connectFlexRadioRig(Context context, FlexRadio flexRadio) {
        long generation = startNetworkConnection();
        FlexConnector connector = new FlexConnector(context, flexRadio, ControlMode.CAT);
        connector.setOnWaveDataReceived((bufferLen, buffer) -> receiveNetworkAudio(generation, bufferLen, buffer));
        connectNetwork(NetworkRoute.FLEX, connector, 3000);
    }

    /** Stop the old link. Network rigs key over CAT whatever the saved choice. Returns the new generation. */
    private long startNetworkConnection() {
        disconnectRig();
        return connectionGeneration.get();
    }

    private void connectNetwork(NetworkRoute route, BaseRigConnector connector, long readDelayMs) {
        // The saved route may have changed while the login or discovery dialog was open.
        BaseRig rig = route == NetworkRoute.forProfile(GeneralVariables.connectMode, GeneralVariables.instructionSet)
                ? route.createRig(GeneralVariables.civAddress, radioCommands) : null;
        attachNetworkRig(rig, route == NetworkRoute.FLEX, connector, readDelayMs);
    }

    /**
     * Attach a network rig and read its frequency after the link's own delay. The delayed read and
     * the link-lock loop belong to this connection only. Package-private for tests.
     */
    void attachNetworkRig(BaseRig rig, boolean flex, BaseRigConnector connector, long readDelayMs) {
        baseRig = rig;
        mutableIsFlexRadioWriter.postValue(rig != null && flex);
        if (rig == null) {
            connector.disconnect();
            ToastMessage.show(getStringFromResource(R.string.network_selection_changed));
            return;
        }
        if (hamRecorder != null) hamRecorder.setDataFromLan();
        // Wi-Fi connectors expose transport state without a common connected callback.
        long generation = connectionGeneration.get();
        handler.post(new Runnable() {
            @Override public void run() {
                if (cleared || generation != connectionGeneration.get()) return;
                if (connector.isConnected()) RadioLinkLocks.hold(application);
                else RadioLinkLocks.release();
                handler.postDelayed(this, 1000);
            }
        });
        rig.setControlMode(ControlMode.CAT);
        RigCallbacks callbacks = new RigCallbacks(true);
        rig.setOnRigStateChanged(callbacks);
        // Even a synchronous connect failure must reach the owner. Icom starts
        // meter polling in setConnector, once the transport has opened.
        connector.setOnRigStateChanged(callbacks);
        try {
            connector.connect();
        } catch (RuntimeException error) {
            LogExt.e(TAG, "Network connection failed", error);
            callbacks.onRunError(error.getMessage());
        }
        rig.setConnector(connector);
        handler.postDelayed(() -> {
            if (callbacks.current() != null) rig.readFreqFromRig();
        }, readDelayMs);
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
        //mutableSerialPortsWriter.postValue(serialPorts);
		//BV6LC
		try {
			//serialPorts = CableSerialPort.listSerialPorts(getContext());
			//mutableSerialPortsWriter.postValue(serialPorts);
			ArrayList<CableSerialPort.SerialPort> ports = CableSerialPort.listSerialPorts(getContext());
			//mutableSerialPortsWriter.postValue(ports);
			mutableSerialPortsWriter.setValue(ports); 

		} catch (Exception e) {
			Log.e(TAG, "Error getting serial ports: " + e.getMessage());
			mutableSerialPortsWriter.postValue(new ArrayList<>()); // post an empty list so the UI doesn't break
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
		handler.postDelayed(() -> {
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
		handler.postDelayed(() -> {
			// back to normal mode
			audioManager.setMode(AudioManager.MODE_NORMAL);
		}, 5000); // 5 s delay
				handler.postDelayed(() -> {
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

	/**
    * Set the rig clock BV6LC
    */
    public void setRigTime(String timeStr) { // 135532 13:55:32
        if (!isRigConnected()) {
			//ToastMessage.show("!isRigConnected");
            return;
        }

        BaseRig owner = baseRig;
        // A delayed clock write belongs only to the session that requested it.
        handler.postDelayed(() -> {
            if (!cleared && owner != null && owner == baseRig && owner.isConnected()) {
                owner.setTimeToRig(timeStr);
            }
        }, 800);
    }
	
	
	/**
	 * Waits for the keying task until the slot's latest start (plus a little): a stalled CAT link
	 * must not hold the transmit thread. A task still queued then does not key, as its own check
	 * fails; one stuck mid-key is followed by the unkey the caller queues on failure.
	 */
	@Override
    protected void onCleared() {
        cleared = true;
        qth.close();
        pskSpotter.close();
        ready.setValue(false);
        timeSync.close();
        handler.removeCallbacksAndMessages(null);
        panel.close();
        if (UiUtcClockTimer != null) UiUtcClockTimer.stop();
        if (ft8SignalListener != null) ft8SignalListener.close();
        if (ft8TransmitSignal != null) {
            ft8TransmitSignal.setActivated(false);
            ft8TransmitSignal.mutableIsTransmitting.removeObserver(transmittingObserver);
            ft8TransmitSignal.dispose();
        }
        if (spectrumListener != null) spectrumListener.close();
        if (hamRecorder != null) hamRecorder.stopRecord();
        transmit.shutdown();
        // Free the ports now: a replacement session may start its servers before cleanup ends.
        if (httpServer != null) httpServer.stop();
        if (sseServer != null) {
            if (GeneralVariables.sseServer == sseServer) GeneralVariables.sseServer = null;
            sseServer.stop();
        }
        sessionCleanup.execute(this::closeConnections);
        super.onCleared();
    }

    private void closeConnections() {
        // Preserve the bounded release window without blocking Service.onDestroy.
        transmit.awaitRelease(2000);
        try {
            disconnectRig();
        } finally {
            handler.post(() -> {
                ft8TransmitSignal = null;
                UiUtcClockTimer = null;
                httpServer = null;
            });
        }
    }

    private final TimeSync timeSync = new TimeSync(this::restartAllTimersIfNeeded,
            this::notifyUtcOffsetUpdated, this::setRigTime, grid -> {
                GeneralVariables.setMyMaidenheadGrid(grid);
                databaseOpr.writeConfig("grid", grid, null);
            });

    public void syncTimeWithGpsOrNetwork(Context context, Activity activity,
                                         Runnable onSuccess, Consumer<String> onError) {
        if (!cleared) timeSync.start(context, activity, onSuccess, onError);
    }

	public void restartAllTimersIfNeeded(int offsetMs) {
		// threshold so small jitter doesn't keep restarting
		if (Math.abs(offsetMs) < 200) {
			LogExt.i("MainViewModel", "⏱ offset " + offsetMs + "ms, skipping timer restart");
			return;
		}

		LogExt.d("MainViewModel", "🔄 offset=" + offsetMs + "ms, restarting all timers");

		handler.post(() -> {
            if (cleared) return;
			if (ft8SignalListener != null) {
				ft8SignalListener.restartTimer();
			}
			if (ft8TransmitSignal != null) {
				ft8TransmitSignal.restartTimer();
			}
		});
				
		
		
	}
}
