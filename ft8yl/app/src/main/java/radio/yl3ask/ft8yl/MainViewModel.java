package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.settings.Settings;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;
import radio.yl3ask.ft8yl.digibrig.HamlibModels;
import radio.yl3ask.ft8yl.rigs.DigibrigLink;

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

import radio.yl3ask.ft8yl.database.DatabaseWork;


import android.annotation.SuppressLint;
import radio.yl3ask.ft8yl.bluetooth.BluetoothAccess;
import android.bluetooth.BluetoothDevice;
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
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.flex.FlexRadio;
import radio.yl3ask.ft8yl.ft8listener.FT8SignalListener;
import radio.yl3ask.ft8yl.ft8listener.OnFt8Listen;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.OnTransmitSuccess;
import radio.yl3ask.ft8yl.html.LogHttpServer;
import radio.yl3ask.ft8yl.icom.WifiRig;
import radio.yl3ask.ft8yl.log.QSLCallsignRecord;
import radio.yl3ask.ft8yl.log.QSLRecord;
import radio.yl3ask.ft8yl.log.SWLQsoList;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.rigs.HamlibLocalRig;
import radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.rigs.NetworkRoute;
import radio.yl3ask.ft8yl.rigs.OnRigStateChanged;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ToastMessage;
import radio.yl3ask.ft8yl.wave.HamRecorder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import radio.yl3ask.ft8yl.log.PskSpotter;
import radio.yl3ask.ft8yl.ui.StateFlows;

import android.app.Application;
import androidx.lifecycle.AndroidViewModel;
import androidx.annotation.NonNull;

import java.util.function.Consumer;

import android.content.Context;

import android.app.Activity;

import android.os.Looper;

import android.os.Build;


//public class MainViewModel extends ViewModel {
//public class MainViewModel extends AndroidViewModel {	
//public class MainViewModel {
public class MainViewModel extends AndroidViewModel {
    private final RadioState.Writer radioState = RadioState.openSession();
    private final MutableLiveData<Boolean> ft4Writer = new MutableLiveData<>(RadioState.current().isFT4);
    public final LiveData<Boolean> ft4Mode = ft4Writer;
	/* 0817 private static MainViewModel instance = null;
	*/
	
	// Startup and readiness transitions are confined to the main thread.
    private final MutableLiveData<Boolean> ready = new MutableLiveData<>(false);
    public final LiveData<Boolean> coreInitialized = ready;
    // A replacement session must wait for the previous radio and HTTP port to close.
    private static final ExecutorService sessionCleanup =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "radio-session-cleanup"));
    private DatabaseWork.Request followQuery;
    private boolean startupRequested;
    private boolean needsStationSetup;
    private volatile boolean cleared;
    private final ConnectionJobs connectionJobs =
            new ConnectionJobs(androidx.lifecycle.ViewModelKt.getViewModelScope(this));

    @androidx.annotation.MainThread
    void startAfterPermission() {
        if (startupRequested || cleared) return;
        startupRequested = true;
        sessionCleanup.execute(() -> handler.post(this::loadConfiguration));
    }

    private void loadConfiguration() {
        if (cleared) return;
        databaseOpr.getQslDxccToMap();
        databaseOpr.getAllConfigParameter(radioState, () -> {
            if (cleared) return;
            String grid = MaidenheadGrid.getMyMaidenheadGrid(application,
                    preferences().gpsPrecision * 2 + 4);
            handler.post(() -> finishStartup(grid));
        }, error -> {
            if (cleared) return;
            startupRequested = false;
            DatabaseWork.report(error);
        });
        databaseOpr.loadCallsignMapGrid();
        getFollowCallsignsFromDataBase();
        if (GeneralVariables.callsignDatabase == null) {
            GeneralVariables.callsignDatabase = CallsignDatabase.getInstance(application, null, 1);
        }
    }

    private void finishStartup(String grid) {
        if (cleared || !radioState.active()) return;
        if (!grid.isEmpty()) {
            settings().setMyMaidenheadGrid(grid);
        }
        // The database can return the frequency before the saved FT4/FT8 mode.
        RadioState radio = RadioState.current();
        ft4Writer.setValue(radio.isFT4);
        bands.reload(radio.isFT4, radio.band);
        needsStationSetup = preferences().myMaidenheadGrid.isEmpty()
                || preferences().myCallsign.isEmpty();
        pskSpotter.setEnabled(preferences().pskReporter);
        kotlinx.coroutines.CoroutineScope scope = androidx.lifecycle.ViewModelKt.getViewModelScope(this);
        StateFlows.collect(scope, settings().getSettings(), changed -> spotFeed.update());
        StateFlows.collect(scope, bands.getStates(), changed -> spotFeed.update());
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
		publishDecodes();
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
    /** Spots of us and our area for the map, collected for as long as the session lasts. */
    public final radio.yl3ask.ft8yl.spots.SpotFeed spotFeed = new radio.yl3ask.ft8yl.spots.SpotFeed();

    /** The one switch for PSK Reporter: the saved setting and this session's spotter change together. */
    public void setPskReporting(boolean enabled) {
        settings().setPskReporter(enabled);
        pskSpotter.setEnabled(enabled);
    }

    //public int decoded_counter = 0;//total decoded count
    /** Committed decode batches and sent rows; the early rows and the on-air row stay separate. */
    private final MessageHistory decodes = new MessageHistory(GeneralVariables.MESSAGE_COUNT);
    private final MutableStateFlow<DecodeRows> decodeUpdates = StateFlowKt.MutableStateFlow(
            new DecodeRows(Collections.emptyList(), Collections.emptyList()));
    /** The Decode list: a new unmodifiable copy after every change, including early decodes and locations. */
    public final StateFlow<DecodeRows> decodeRows = FlowKt.asStateFlow(decodeUpdates);
    /** The Calling list: messages that involve us or a followed station. */
    private final MessageHistory calling = new MessageHistory(GeneralVariables.MESSAGE_COUNT);
    private final MutableStateFlow<List<Ft8Message>> callingUpdates = StateFlowKt.MutableStateFlow(Collections.emptyList());
    /** The Calling list, oldest first: a new unmodifiable copy after every change. */
    public final StateFlow<List<Ft8Message>> callingRows = FlowKt.asStateFlow(callingUpdates);
    /** Calling, reply and TX enable commands for every screen. */
    public final CallingCommands calls = new CallingCommands(
            () -> this.cleared ? null : this.ft8TransmitSignal, calling, this::addToCalling);
    private ArrayList<Ft8Message> earlyFt8Messages = new ArrayList<>();

    /**
     * Our transmission while on air, shown as the last row of the Decode and Calling lists.
     * When it ends it moves into both lists as a "Sent" row. Null when not transmitting.
     */
    private final MutableLiveData<Ft8Message> transmitRowWriter = new MutableLiveData<>();
    public final LiveData<Ft8Message> transmitRow = transmitRowWriter;
    private final MutableStateFlow<TxStatus> txUpdates = StateFlowKt.MutableStateFlow(TxStatus.OFF);
    /** Off, enabled or transmitting (unavailable in phone mode), for the tab bar's TX readout. */
    public final StateFlow<TxStatus> txStatus = FlowKt.asStateFlow(txUpdates);
    private final androidx.lifecycle.Observer<Boolean> txStatusObserver = changed -> publishTxStatus();

    private void publishTxStatus() {
        FT8TransmitSignal tx = ft8TransmitSignal;
        txUpdates.setValue(TxStatus.of(Boolean.TRUE.equals(phoneModeWriter.getValue()),
                tx == null ? null : tx.mutableIsActivated.getValue(),
                tx == null ? null : tx.mutableIsTransmitting.getValue(),
                tx != null && tx.watchdog.hasExpired()));
    }

    private final androidx.lifecycle.Observer<Boolean> transmittingObserver = on -> {
        if (Boolean.TRUE.equals(on)) showTransmitRow(); else finishTransmitRow();
    };

    private void showTransmitRow() {
        FT8TransmitSignal signal = ft8TransmitSignal;
        Ft8Message current = signal == null ? null : signal.getCurrentMessage();
        if (current == null || current.transmitState == null || !current.transmitState.isCurrent()) return;
        Ft8Message row = new Ft8Message(current);
        row.isTransmitRow = true;
        row.utcTime = UtcTimer.getSystemTime();
        RadioState radio = current.transmitState;
        lastMapTransmission = row;
        transmitRowWriter.setValue(row);
        // ponytail: fixed safety net in case the end of transmission is never reported
        long slotMs = radio.isFT4 ? 7500 : 15000;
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
        publishDecodes();
        publishCalling();
    }

    /** Take this row, not an equal one, off the Decode list (swipe). */
    public void removeDecode(Ft8Message message) {
        if (decodes.remove(message)) publishDecodes();
    }

    /** Snapshot and publish under the history lock, so a slower writer cannot publish older rows last. */
    private void publishDecodes() {
        synchronized (decodes) {
            decodeUpdates.setValue(new DecodeRows(Collections.unmodifiableList(decodes.snapshot()),
                    Collections.unmodifiableList(MessageHistory.slotRows(earlyFt8Messages))));
        }
    }

    public UtcTimer UiUtcClockTimer;//timer that triggers synchronized actions


    //public CallsignDatabase callsignDatabase = null;//callsign info database
    public DatabaseOpr databaseOpr;//database for config and related data


    private final MutableLiveData<Integer> mutable_Decoded_CounterWriter = new MutableLiveData<>();//total decoded count


    public final LiveData<Integer> mutable_Decoded_Counter = mutable_Decoded_CounterWriter;
    public int currentDecodeCount = 0;//count decoded this time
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
        RadioState radio = RadioState.current();
        return tx != null && tx.band == radio.band
                && (tx.signalFormat == FT8Common.FT4_MODE) == radio.isFT4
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
            handler::post, this::publishDecodes);
    /** Radio PTT I/O runs here in order: off the main thread, and a key can't overtake a pending unkey. */
	
	// decode duration (ms)
    private volatile long lastDecodeAt;
    public boolean hasRecentDecode() {
        long at = lastDecodeAt;
        return at != 0 && android.os.SystemClock.elapsedRealtime() - at < (RadioState.current().isFT4 ? 22500 : 45000);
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
    private final MutableStateFlow<Boolean> markMessageUpdates = StateFlowKt.MutableStateFlow(true);
    /** Whether the waterfall labels decoded messages; shared by both spectrum screens and the web page. */
    public final StateFlow<Boolean> markMessages = FlowKt.asStateFlow(markMessageUpdates);
    public void setMarkMessages(boolean on) { markMessageUpdates.setValue(on); }

    //rig control method
    /** The band rows and the selected one; views render it, only requestReceiveDial tunes. */
    public final BandSelection bands = new BandSelection(ft4 -> OperationBand.load(getApplication(), ft4));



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
            stopTransmit();
            radioState.disconnect();
            invalidateDecode();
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
            invalidateRadioContext();
            DigibrigLink router = connectedRig.digibrig();
            transmit.forgetNetworkSimplex();
            if (connectedRig.usesHamlib()) {
                panel.unconfirmRoute();
                if (router != null) {
                    RadioLinkLocks.hold(application);
                    router.readInitialState();
                    if (current() == null) return;
                    try {
                        router.connector().setSettings(panel.settingsCheck(() -> current() != null));
                    } catch (java.io.IOException gone) {
                        onRunError(gone.getMessage());
                        return;
                    }
                }
                panel.reapplySettings(() -> current() != null);
            }
            refreshRadioPanel();
            connectedRig.SSE_connect(TAG);
            if (current() == null) return;
            if (preferences().connectMode != ConnectMode.DIGIBRIG) GeneralVariables.btListen = true;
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
            if (!rig.usesHamlib())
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
            if (preferences().connectMode == ConnectMode.DIGIBRIG) {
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

        publishDecodes();

        //create the listener; its callbacks handle decoding, transmitting, adding followed callsigns, etc.
		if (ft8SignalListener != null) {
			ft8SignalListener.close();  // stop the timer
			ft8SignalListener = null;
		}
		
		
        ft8SignalListener = new FT8SignalListener(databaseOpr, transmitter, new OnFt8Listen() {
            @Override
            public void beforeListen(long utc) {
                if (!RadioState.current().phoneMode) mutableIsDecodingWriter.postValue(true);
            }

            @Override
            public void onEarlyDecode(ArrayList<Ft8Message> messages) {
                if (RadioState.current().phoneMode && !messages.isEmpty()) return;
                synchronized (decodes) {
                    if (earlyFt8Messages.isEmpty() && messages.isEmpty()) return;
                    for (Ft8Message message : messages) message.isEarlyDecode = true;
                    earlyFt8Messages = messages;
                    if (spectrumListener != null) spectrumListener.setEarlyMessages(messages);
                }
                publishDecodes();
            }

            /** The transmitter hears every decode: an empty one is a call without an answer. */
            private void sequence(long utc, List<Ft8Message> messages, Settings slotSettings, RadioState radio) {
                FT8TransmitSignal transmit = ft8TransmitSignal;
                if (transmit == null || radio.phoneMode) return;
                if (transmit.isActivated()) transmit.parseMessages(utc, messages, slotSettings, radio);
                else transmit.remember(messages);
            }

			// after decoding
            @Override
            public void afterDecode(long utc, float offsetSeconds, RadioState radio, long durationMs,
                                    ArrayList<Ft8Message> messages, boolean isDeep, Settings slotSettings) {
                if (cleared || !radio.isCurrent()) return;
                boolean ft4 = radio.isFT4;
                lastDecodeAt = android.os.SystemClock.elapsedRealtime();
                decodeDurationMs.postValue(durationMs);
                if (radio.phoneMode) mapDecodes.postValue(new ArrayList<>());
                else if (!wasMapTransmitSlot(utc)) mapDecodes.postValue(new ArrayList<>(messages));
                if (radio.phoneMode || messages.isEmpty()) {
                    sequence(utc, messages, slotSettings, radio);
                    onEarlyDecode(new ArrayList<>());
                    return;
                }
                for (Ft8Message message : messages) FT8ForegroundService.incomingCall(message);
                long historyGeneration;
                synchronized (decodes) {
                    historyGeneration = qth.generation();
                    earlyFt8Messages.clear();
                    decodes.addAll(MessageHistory.slotRows(messages));
                }
                publishDecodes();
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

                sequence(utc, messages, slotSettings, radio);

                if (!radio.isCurrent()) return;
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

                if (slotSettings.saveDecodes) {
                    databaseOpr.writeMessage(messages);//write SWL messages to the database
                }
                //detect SWL QSOs and save them to qsoList in SWLQSOTable
                if (slotSettings.saveSwlQsos) {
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
                pskSpotter.report(messages, ft4, databaseOpr, slotSettings);
            }
        });

        ft8SignalListener.setOnWaveDataListener((duration, startMonoMs, checkpointMs, onCheckpoint, onDone) -> {
            if (hasReceiveInput())
                hamRecorder.getVoiceData(duration, true, checkpointMs, onCheckpoint, onDone, startMonoMs);
            else LogExt.d(TAG, "No receive audio; slot not captured");
        });

        //spectrum listener
        spectrumListener = new SpectrumListener(hamRecorder, this::hasReceiveInput, transmitter,
                () -> preferences().autoAfNoiseFloor);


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
                settings().getVolume(), tx::setVolume);
        ft8TransmitSignal.mutableIsTransmitting.observeForever(transmittingObserver);
        ft8TransmitSignal.mutableIsActivated.observeForever(txStatusObserver);
        ft8TransmitSignal.mutableIsTransmitting.observeForever(txStatusObserver);
	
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
		
		
        if (preferences().connectMode == ConnectMode.DIGIBRIG) {
            connectionJobs.restorePairing(
                    () -> new radio.yl3ask.ft8yl.digibrig.PairingStore(application).load(),
                    saved -> {
                        if (cleared || preferences().connectMode != ConnectMode.DIGIBRIG || baseRig != null) return;
                        if (saved == null) ToastMessage.show("Select Digibrig and pair to reconnect");
                        else connectDigibrig(saved.address, saved.material);
                    }, error -> {
                        LogExt.e(TAG, "Could not restore Digibrig pairing", error);
                        ToastMessage.show("Could not restore Digibrig pairing; select it again");
                    });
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
            //if (msg.getCallsignFrom().equals(preferences().myCallsign)
            if (GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom()) 			//sent by me
                    //|| msg.getCallsignTo().equals(preferences().myCallsign)
                    || GeneralVariables.checkIsMyCallsign(msg.getCallsignTo()) 		//addressed to me
                    || GeneralVariables.callsignInFollow(msg.getCallsignFrom())		// sender is a followed callsign
                    || (GeneralVariables.callsignInFollow(msg.getCallsignTo()) && (msg.getCallsignTo() != null))
                    //|| (preferences().autoFollowCQ && msg.checkIsCQ())) 			{//is CQ and following CQ is allowed
					||  msg.checkIsCQ()) 											{//is CQ
                //check whether the callsign was already worked
                msg.isQSL_Callsign = GeneralVariables.checkQSLCallsign(msg.getCallsignFrom());
				msg.isFollow_Callsign = GeneralVariables.callsignInFollow(msg.getCallsignFrom());
				
                if (!GeneralVariables.checkIsExcludeCallsign(msg.callsignFrom)) {//add only if not an excluded prefix
                    included.add(msg);
                }
            }
        }
        calling.addAll(MessageHistory.slotRows(included));
        publishCalling();
    }

    /** Put a message the user acted on into the Calling list. */
    public void addToCalling(Ft8Message message) {
        calling.add(message);
        publishCalling();
    }

    /** Take this row, not an equal one, off the Calling list (swipe). */
    public void removeFromCalling(Ft8Message message) {
        if (calling.remove(message)) publishCalling();
    }

    /** Snapshot and publish under the history lock, so a slower writer cannot publish older rows last. */
    private void publishCalling() {
        synchronized (calling) {
            callingUpdates.setValue(Collections.unmodifiableList(calling.snapshot()));
        }
    }

    /**
     * Clear the transmit message list
     */
    public void clearTransmittingMessage() {
        calling.clear();
        publishCalling();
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
        publishDecodes();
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
        if (followQuery != null) followQuery.cancel();
        followQuery = databaseOpr.getFollowCallsigns(new OnAfterQueryFollowCallsigns() {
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
    private final MutableLiveData<Boolean> phoneModeWriter = new MutableLiveData<>(RadioState.current().phoneMode);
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
        if (!radioState.active()) return;
        RadioState previous = RadioState.current();
        boolean changed = phone != previous.phoneMode;
        ft8TransmitSignal.setActivated(false);
        radioState.mode(phone, ft4);
        ft8TransmitSignal.followRadio();
        mutableIsDecodingWriter.postValue(false);
        phoneModeWriter.setValue(phone);
        publishTxStatus();
        DigibrigConnector link = receiveDigibrig();
        if (changed && link != null) link.setReceiveRate(phone ? 48000 : digitalReceiveRate());
        if (phone) {
            ft8SignalListener.stopListen();
        } else {
            stopListening();
            if (ft4 != previous.isFT4) {
                databaseOpr.writeConfig("ft4ft8Mode", ft4 ? "0" : "1", null);
                // FT4 has its own dial frequencies.
                bands.reload(ft4, previous.band);
            }
            ft4Writer.setValue(ft4);
            if (ft8SignalListener.isListening()) ft8SignalListener.restartTimer();
            else ft8SignalListener.startListen();
            ft8TransmitSignal.restartTimer();
        }
        if (changed && isRigConnected()) {
            requestReceiveMode(preferences().modulation(phone));
        }
    }

    final ListeningTimeout listeningTimeout = new ListeningTimeout();

    public boolean keepListeningOvernight() { return listeningTimeout.overnight(); }
    public void setKeepListeningOvernight(boolean enabled) {
        listeningTimeout.setOvernight(enabled);
    }

    public int digitalReceiveRate() {
        return preferences().digitalReceiveRate;
    }

    public void setDigitalReceiveRate(int hz) {
        settings().setDigitalReceiveRate(hz);
        DigibrigConnector connector = receiveDigibrig();
        if (connector != null && !RadioState.current().phoneMode) connector.setReceiveRate(hz);
    }

    public DigibrigConnector receiveDigibrig() {
        BaseRig rig = baseRig;
        DigibrigLink router = rig == null ? null : rig.digibrig();
        if (router == null) return null;
        try { return router.connector(); }
        catch (java.io.IOException gone) { return null; }
    }

    private boolean hasReceiveInput() {
        if (preferences().connectMode != ConnectMode.DIGIBRIG) return true;
        DigibrigConnector connector = receiveDigibrig();
        // Longer than One UI's 1-3 s freezes: right after one the capture can run before the
        // audio thread has delivered anything, and the slot is still in the recorder's history.
        return connector != null && connector.hasRecentAudio(4_000);
    }

    public boolean canListen() {
        return RadioState.current().phoneMode && isRigConnected()
                && (preferences().connectMode == ConnectMode.DIGIBRIG
                || preferences().connectMode == ConnectMode.NETWORK);
    }

    public void startListening() {
        if (!canListen()) return;
        monitoredRig = baseRig;
        DigibrigConnector link = receiveDigibrig();
        if (link != null) link.setPhoneMonitor(samples -> {
            if (monitoredRig != null && monitoredRig == baseRig && RadioState.current().phoneMode)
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
        if (monitoredRig != null && monitoredRig == baseRig && RadioState.current().phoneMode)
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
            panel.requireValidated(rig);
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

    RadioPanelController.Link link() { return baseRig; }

    private final class PanelHost implements RadioPanelController.Host {
        @Override public RadioPanelController.Link link() { return MainViewModel.this.link(); }
        @Override public long connection() { return connectionGeneration.get(); }
        @Override public boolean closed() { return cleared; }
        @Override public boolean transmitting() { return isTransmitAudioActive(); }
        @Override public boolean dialBusy() { return dial.hasWork(); }
        @Override public void confirmReceive(RadioPanelController.Link owner, long hz,
                                             ReceiveSpectrum spectrum, boolean routeChanged) {
            synchronized (dial) {
                if (owner == null || owner != baseRig || !radioState.active()) return;
                boolean changed = RadioState.current().band != hz;
                if (radioState.receive(hz, spectrum, routeChanged)) invalidateDecode();
                if (changed) recordFrequency(hz, true, true);
            }
            if (owner.getFreq() != hz) owner.setFreq(hz);
        }
        @Override public void invalidateDsp() { invalidateRadioContext(); }
        @Override public void reportError(String message) { reportRigError(message); }
        @Override public void notice(String message) { ToastMessage.show(message); }
        @Override public void post(Runnable task) { handler.post(task); }
        @Override public void prestage() { if (ft8TransmitSignal != null) ft8TransmitSignal.prestage(); }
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
    public void retryReceiveControls() { panel.retryReceiveControls(); }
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
                    && preview.hz != RadioState.current().band;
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

    public boolean receiveDialBusy() {
        return dial.hasWork() || bands.getCurrent().pendingHz > 0;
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
        if (preferences().connectMode == ConnectMode.NETWORK && isRigConnected())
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
        if (rig != null && rig.usesHamlib() && isRigConnected()) {
            // The radio reports the dial it took before this ends, so the row shown is the radio's.
            panel.queue(cat -> {
                if (bandRequestGeneration.get() != request || !radioState.active()) return;
                cat.tuneReceive(hz);
                panel.applyMgmMode(cat);
            }, () -> bands.finished(pending));
        } else if (rig != null && rig.isConnected() && preferences().connectMode == ConnectMode.NETWORK) {
            // Confirmed through onFreqChanged; a failure ends the request in the dial port.
            requestSpectrumDial(panel.panel(null, new long[0], false, true, link(), null), false, hz);
        } else {
            onOperatingFrequency(hz, false);
            bands.finished(pending);
            setOperationBand();
        }
    }

    /** Called with a frequency the radio confirmed (or chosen offline); only that is restored on the next start. */
    private void invalidateRadioContext() {
        radioState.invalidate();
        invalidateDecode();
    }

    private void invalidateDecode() {
        if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
        mutableIsDecodingWriter.postValue(false);
    }

    private void onOperatingFrequency(long hz, boolean fromRadio) {
        synchronized (dial) {
            if (!radioState.active()) return;
            boolean changed = radioState.tune(hz);
            if (changed) invalidateDecode();
            recordFrequency(hz, fromRadio, changed);
        }
    }

    private void recordFrequency(long hz, boolean fromRadio, boolean changed) {
        if (changed) {
            mapDecodes.postValue(new ArrayList<>());
            if (ft8TransmitSignal != null) ft8TransmitSignal.followRadio();
        }
        bands.confirmed(hz);
        // During a drag the controller saves the dial once tuning settles.
        if (!dial.confirmed(hz, fromRadio)) {
            if (fromRadio) showFrequencyChange(hz);
            if (changed) saveOperatingFrequency(hz);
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
        RadioState requested = RadioState.current();
        final long requestedFrequency = requested.band;
        if (requestedRig == null || !isRigConnected()) return;
        if (requestedRig.usesHamlib()) {
            panel.queue(cat -> {
                if (bandRequestGeneration.get() != request || !requested.isCurrent()) return;
                cat.tuneReceive(requestedFrequency);
                panel.applyMgmMode(cat);
            }, false);
            return;
        }

        Runnable tune = () -> {
            if (bandRequestGeneration.get() != request || baseRig != requestedRig
                    || !requested.isCurrent() || !isRigConnected()) return;
            requestSpectrumDial(panel.panel(null, new long[0], false, true, link(), null), false, requestedFrequency);
        };
        if (requested.phoneMode) { tune.run(); return; }
        requestedRig.setUsbModeToRig();
        // Some rigs require a delay between mode and frequency commands.
        connectionJobs.delayRigCommand(tune);
    }

    public void setCivAddress() {
        if (baseRig != null) {
            baseRig.setCivAddress(preferences().civAddress);
        }
    }

    /** The saved control mode changed: VOX drops the rig, and a USB rig takes the new PTT line. */
    public void setControlMode() {
        BaseRig rig = baseRig;
        if (rig == null) return;
        if (preferences().controlMode == ControlMode.VOX) disconnectRig();
        // Bluetooth, network and Digibrig links always key over CAT.
        else if (preferences().connectMode == ConnectMode.USB_CABLE) rig.setControlMode(preferences().controlMode);
    }

    /**
     * How the connected rig keys: set by its connection, which may differ from the saved choice in
     * preferences().controlMode (USB turns VOX into CAT; other links always use CAT).
     */
    int liveControlMode() {
        BaseRig rig = baseRig;
        return rig != null ? rig.getControlMode() : preferences().controlMode;
    }

	
	
	
	



    /**
     * Connect the rig over USB
     *
     * @param context context
     * @param port    serial port
     */
    public void connectCableRig(Context context, CableSerialPort.SerialPort port) {
        // USB keeps a chosen RTS or DTR PTT line; only VOX becomes CAT.
        int control = preferences().controlMode == ControlMode.VOX ? ControlMode.CAT : preferences().controlMode;
        connectHamlibLocal(
                "usb/" + port.vendorId + "/" + port.productId + "/" + port.portNum, control, null,
                rig -> new CableConnector(context, port, preferences().baudRate, control, rig));
    }

    /**
     * The local Hamlib route shared by USB and Bluetooth: stop the old link, attach the transport,
     * then read the radio once the rig reports ready.
     */
    private void connectHamlibLocal(String profile, int control, Runnable beforeFirstRead,
            java.util.function.Function<HamlibLocalRig, BaseRigConnector> transport) {
        if (cleared) return;
        if (isTransmitAudioActive()) {
            ToastMessage.show("Wait for transmission to end before connecting a radio");
            return;
        }
        radio.yl3ask.ft8yl.digibrig.HamlibModels.Model model =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.resolve(radio.yl3ask.ft8yl.digibrig.HamlibModels.list(), preferences().hamlibModel);
        if (model == null) {
            ToastMessage.show("Select a Hamlib radio model in settings");
            return;
        }
        if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
        disconnectRig();
        HamlibLocalRig rig = new HamlibLocalRig(
                model.id, model.usesCivAddress() ? preferences().civAddress : -1,
                model.toString(), control, new RigCallbacks(),
                ready -> connectionJobs.start(() -> {
                    if (cleared || baseRig != ready || !ready.isConnected()) return;
                    if (beforeFirstRead != null) beforeFirstRead.run();
                    ready.readFreqFromRig();
                }),
                lost -> connectionJobs.start(() -> {
                    if (cleared || baseRig != lost || lost.isConnected()) return;
                    connectionJobs.disconnect();
                    if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
                }));
        panel.connected(profile, model);
        baseRig = rig;
        BaseRigConnector connector = transport.apply(rig);
        rig.attachTransport(connector);
        hamRecorder.setDataFromMic();
        connectionJobs.start(connector::connect);
    }

    private void stopTransmit() {
        FT8TransmitSignal tx = ft8TransmitSignal;
        if (tx != null) tx.setActivated(false);
    }

	public synchronized void disconnectRig() {
        connectionJobs.disconnect();
        synchronized (dial) {
            connectionGeneration.incrementAndGet();
            dial.reset();
            radioState.disconnect();
        }
        stopListening();
        if (baseRig != null) {
            GeneralVariables.btListen = false;
            // Whatever connects next, the operator turns TX on again.
            if (!cleared) stopTransmit();
            if (baseRig.digibrig() != null) lastDecodeAt = 0;
        }
        transmit.forgetNetworkSimplex();
        panel.disconnected();
        invalidateDecode();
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
	
	

    @SuppressLint("MissingPermission")
    /**
     * The user's Enable / Stop TX. Turning on first tries the selected Bluetooth CAT radio and
     * clears SWL mode, as the Calling screen's button always did.
     */
    public void toggleTransmitFromUser() {
        if (ft8TransmitSignal != null && !ft8TransmitSignal.isActivated()) {
            Settings saved = AppContext.preferences();
            if (saved.controlMode == ControlMode.CAT && saved.connectMode == ConnectMode.BLUE_TOOTH
                    && !GeneralVariables.btListen) {
                connectBluetoothRig(AppContext.getContext(), saved.btName);
            }
            GeneralVariables.setSwl(0.0f);
        }
        calls.toggleTransmit();
    }

    public void connectBluetoothRig(Context context, String name) {
        if (name == null || name.isEmpty()) return;
        try {
            for (BluetoothDevice device : BluetoothAccess.requireAdapter(context).getBondedDevices()) {
                if (name.equals(device.getName()) || name.equals(device.getAddress())) {
                    connectBluetoothRig(context, device);
                    return;
                }
            }
        } catch (SecurityException | IllegalStateException unavailable) {
            ToastMessage.show(unavailable.getMessage());
        }
    }

    public boolean connectBluetoothRig(Context context, BluetoothDevice device) {
        try {
            BluetoothAccess.requireAdapter(context);
        } catch (SecurityException | IllegalStateException unavailable) {
            ToastMessage.show(unavailable.getMessage());
            return false;
        }
        String address = device.getAddress();
        connectHamlibLocal("bluetooth/" + address, ControlMode.CAT, this::setBlueToothOn,
                rig -> new BluetoothRigConnector(context, address, ControlMode.CAT));
        return true;
    }

    /** Attach the selected radio's CAT rig to Digibrig. */
    public synchronized boolean connectDigibrig(String address,
            radio.yl3ask.ft8yl.digibrig.PairingMaterial pairing) {
        if (cleared) return false;
        if (ft8TransmitSignal != null && ft8TransmitSignal.isTransmitting()) {
            ToastMessage.show("Wait for transmission to end before connecting Digibrig");
            return false;
        }
        java.util.List<radio.yl3ask.ft8yl.digibrig.HamlibModels.Model> models =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.list();
        Settings profile = preferences();
        int savedModel = profile.hamlibModel;
        radio.yl3ask.ft8yl.digibrig.HamlibModels.Model model =
                radio.yl3ask.ft8yl.digibrig.HamlibModels.byId(models, savedModel);
        if (model == null) {
            ToastMessage.show("Select a Hamlib radio model in Digibrig settings");
            return false;
        }
        if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
        disconnectRig();
        long generation = connectionGeneration.get();
        if (preferences().connectMode != ConnectMode.DIGIBRIG) settings().setConnectMode(ConnectMode.DIGIBRIG);
        panel.connected("digibrig/" + address, model);
        baseRig = new HamlibDigibrigRig(profile.civAddress, model.toString(), transmitter);
        hamRecorder.setDataFromLan();
        mutableIsFlexRadioWriter.postValue(false);
        radio.yl3ask.ft8yl.digibrig.DigibrigConnector connector =
                new radio.yl3ask.ft8yl.digibrig.DigibrigConnector(ControlMode.CAT,
                        address, pairing.certificateDer(), pairing.token(),
                        profile.baudRate, model.id,
                        model.usesCivAddress() ? profile.civAddress : -1,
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
                            invalidateRadioContext();
                            if (ft8TransmitSignal != null) ft8TransmitSignal.setActivated(false);
                        }, transmitter);
        connector.setReceiveRate(RadioState.current().phoneMode ? 48000 : digitalReceiveRate());
        baseRig.setControlMode(ControlMode.CAT);
        baseRig.setOnRigStateChanged(new RigCallbacks());
        baseRig.setConnector(connector);
        LogExt.i(TAG, "Starting Digibrig session");
        connectionJobs.start(connector::connect);
        return true;
    }

    public void connectWifiRig(NetworkRoute route) {
        if (cleared) return;
        Settings profile = preferences();
        WifiRig wifiRig = route.login(profile.icomIp, profile.icomUdpPort,
                profile.icomUserName, profile.icomPassword);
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
        if (cleared) return;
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
        Settings profile = preferences();
        BaseRig rig = route == NetworkRoute.forProfile(profile.connectMode, profile.instructionSet)
                ? route.createRig(profile.civAddress, radioCommands) : null;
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
        rig.setControlMode(ControlMode.CAT);
        RigCallbacks callbacks = new RigCallbacks(true);
        rig.setOnRigStateChanged(callbacks);
        // Even a synchronous connect failure must reach the owner. Icom starts
        // meter polling in setConnector, once the transport has opened.
        connector.setOnRigStateChanged(callbacks);
        connectionJobs.network(() -> {
            try {
                connector.connect();
            } catch (RuntimeException error) {
                LogExt.e(TAG, "Network connection failed", error);
                callbacks.onRunError(error.getMessage());
            }
            if (callbacks.current() == rig) rig.setConnector(connector);
        }, readDelayMs, () -> {
            if (callbacks.current() == rig) rig.readFreqFromRig();
        }, () -> {
            if (callbacks.current() != rig) return false;
            if (connector.isConnected()) RadioLinkLocks.hold(application);
            else RadioLinkLocks.release();
            return true;
        });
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


    private void setBlueToothOn() {
        AudioManager audio = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) return;
        if (!audio.isBluetoothScoAvailableOffCall()) {
            ToastMessage.show(getStringFromResource(R.string.does_not_support_recording));
        }
        audio.setMode(AudioManager.MODE_NORMAL);
        audio.stopBluetoothSco();
        audio.setBluetoothScoOn(true);
        audio.startBluetoothSco();
        connectionJobs.settleSco(true, () -> audio.setSpeakerphoneOn(false));
        if (isBTConnected()) ToastMessage.show(getStringFromResource(R.string.bluetooth_headset_mode));
        GeneralVariables.btListen = true;
    }

    public void setBlueToothOff() {
        if (cleared) return;
        GeneralVariables.btListen = false;
        AudioManager audio = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) return;
        if (audio.isBluetoothScoOn()) {
            audio.stopBluetoothSco();
            audio.setBluetoothScoOn(false);
        }
        connectionJobs.settleSco(false, () -> {
            audio.setMode(AudioManager.MODE_NORMAL);
            audio.setSpeakerphoneOn(true);
        });
        if (preferences().controlMode == ControlMode.CAT && preferences().connectMode == ConnectMode.BLUE_TOOTH)
            ToastMessage.show(getStringFromResource(R.string.bluetooth_Headset_mode_cancelled));
    }

    /**
     * Whether Bluetooth is connected
     *
     * @return true if connected
     */
    public boolean isBTConnected() {
        return BluetoothAccess.headsetConnected(application);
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
        connectionJobs.delayRigCommand(() -> {
            if (!cleared && owner != null && owner == baseRig && owner.isConnected()) {
                owner.setTimeToRig(timeStr);
            }
        });
    }
	
	
    @Override
    protected void onCleared() {
        cleared = true;
        radioState.close();
        if (followQuery != null) followQuery.cancel();
        connectionJobs.close();
        qth.close();
        pskSpotter.close();
        spotFeed.close();
        ready.setValue(false);
        timeSync.close();
        handler.removeCallbacksAndMessages(null);
        panel.close();
        if (UiUtcClockTimer != null) UiUtcClockTimer.stop();
        if (ft8SignalListener != null) ft8SignalListener.close();
        if (ft8TransmitSignal != null) {
            ft8TransmitSignal.setActivated(false);
            ft8TransmitSignal.mutableIsTransmitting.removeObserver(transmittingObserver);
            ft8TransmitSignal.mutableIsActivated.removeObserver(txStatusObserver);
            ft8TransmitSignal.mutableIsTransmitting.removeObserver(txStatusObserver);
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
                settings().setMyMaidenheadGrid(grid);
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
