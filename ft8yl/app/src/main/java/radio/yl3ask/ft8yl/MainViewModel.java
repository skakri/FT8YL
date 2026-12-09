package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.radio.RadioController;
/**
 * -----2022.5.6-----fGetQTHRunnable
 * MainViewModel类，用于解码FT8信号以及保存与解码有关的变量数据。生存于APP的整个生命周期。
 * 1.解码的总条数。decoded_counter和mutable_Decoded_CounterdisconnectRig，将出现
 * 连续的周期内录音动作重叠，造成第二个录音动作失败。所以，第二个周期的录音开始前，要停止前一个周期的录音，造成的结果就是每一次录音
 * 的开始时间要晚于周期开始300毫秒（模拟器的结果），实际录音的长度一般在14.77秒左右
 * <p>
 *
 * 2023-08-16 由DS1UFX提交修改（基于0.9版），增加(tr)uSDX audio over cat的支持。
 *
 * @author BG7YOZ
 * @date 2022.8.22
 * 2025/11/18 修正發射時Transmit還是Null時的問題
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
	
	// 錄音權限是否取得
	public final MutableLiveData<Boolean> audioPermissionGranted = new MutableLiveData<>(false);
	private boolean recorderInitialized = false;
	public final MutableLiveData<Boolean> coreInitialized = new MutableLiveData<>(false);
	public final MutableLiveData<Boolean> isReady = new MutableLiveData<>(false);
	private boolean coreInitStarted = false;
    private volatile boolean cleared;
	
	public MutableLiveData<Boolean> showFloatView = new MutableLiveData<>(true);
	
	private boolean spectrumRunning = false;
	
	
	
	
	public void onAudioPermissionGranted() {
        //audioPermissionGranted.postValue(true);
		//audioPermissionGranted.setValue(true); // ✅ 改 setValue，避免還沒生效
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
    initAll();  // 你原本建構子的初始化全部搬進去
	}
	*/
	public MainViewModel(@NonNull Application application) {
        super(application);
        this.application = application;
		//initAll();  // 你原本建構子的初始化全部搬進去
		initBasics();   // ⭐只做資料庫、LiveData初始值等，不 start 任何東西
    }
	
	private void initBasics() {
		LogExt.d(TAG, "initBasics()");

		databaseOpr = DatabaseOpr.getInstance(getContext(), "data.db");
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
			throw new IllegalStateException("MainViewModel尚未初始化");
		}
		return instance;
	}
	*/
	
	
	
    String TAG = "MainViewModel";
    public boolean configIsLoaded = false;
	private boolean audioPermissionGrantedFlag = false;
	
	public PSKReporter pskReport; // 公共的 PSKReporter 實例

    private static MainViewModel viewModel = null;//当前存在的实例。
    //public static Application application;

    /** 供跨 Activity 共用：由 MainActivity 設定，GridTrackerMainActivity 取用 */
    public static void setMainInstance(MainViewModel vm) { viewModel = vm; }
    public static MainViewModel getMainInstance() { return viewModel; }


    //public int decoded_counter = 0;//解码的总条数
    public final ArrayList<Ft8Message> ft8Messages = new ArrayList<>();//消息列表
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

    public UtcTimer UiUtcClockTimer;//同步触发动作的计时器。


    //public CallsignDatabase callsignDatabase = null;//呼号信息的数据库
    public DatabaseOpr databaseOpr;//配置信息，和相关数据的数据库


    public MutableLiveData<Integer> mutable_Decoded_Counter = new MutableLiveData<>();//解码的总条数
    public int currentDecodeCount = 0;//本次解码的条数
    public MutableLiveData<ArrayList<Ft8Message>> mutableFt8MessageList = new MutableLiveData<>();//消息列表
    public MutableLiveData<Long> timerSec = new MutableLiveData<>();//当前UTC时间。更新频率由UtcTimer确定，未触发时约100毫秒。
    public MutableLiveData<Boolean> mutableIsRecording = new MutableLiveData<>();//是否处于录音状态
    public MutableLiveData<Boolean> mutableHamRecordIsRunning = new MutableLiveData<>();//HamRecord是否运转
    public MutableLiveData<Float> mutableTimerOffset = new MutableLiveData<>();//本周期的时间延迟
    public MutableLiveData<Boolean> mutableIsDecoding = new MutableLiveData<>();//会触发频谱图中的标记动作
    public ArrayList<Ft8Message> currentMessages = null;//本周期解码的消息（用于画到频谱上）

    public MutableLiveData<Boolean> mutableIsFlexRadio = new MutableLiveData<>();//是不是flex电台
    public MutableLiveData<Boolean> mutableIsXieguRadio = new MutableLiveData<>();//是不是flex电台

    private final ExecutorService getQTHThreadPool = Executors.newCachedThreadPool();
    private final ExecutorService sendWaveDataThreadPool = Executors.newCachedThreadPool();
    /** Radio PTT I/O runs here in order: off the main thread, and a key can't overtake a pending unkey. */
    private final ExecutorService pttExecutor = Executors.newSingleThreadExecutor();
    private final GetQTHRunnable getQTHRunnable = new GetQTHRunnable(this);
	
	// 解碼耗時（毫秒）
    private volatile long lastDecodeAt;
    public boolean hasRecentDecode() {
        long at = lastDecodeAt;
        return at != 0 && android.os.SystemClock.elapsedRealtime() - at < (GeneralVariables.isFT4 ? 22500 : 45000);
    }
	private final MutableLiveData<Long> decodeDurationMs = new MutableLiveData<>(0L);
	public LiveData<Long> getDecodeDurationMs() {
		return decodeDurationMs;
	}
	
	

	//用于显示生成共享日志过程的变量
    public MutableLiveData<String> mutableShareInfo=new MutableLiveData<>("");//分享数据的状态
    public MutableLiveData<Integer> mutableSharePosition=new MutableLiveData<>(0);//分享数据当前的位置
    public MutableLiveData<Boolean> mutableShareRunning=new MutableLiveData<>(false);//是否正在生成分享数据
    public MutableLiveData<Integer> mutableShareCount=new MutableLiveData<>(0);//共享的总数
    public MutableLiveData<Boolean> mutableImportShareRunning=new MutableLiveData<>(false);//是否正在导入分享数据

	// GPS_TIME
	private final MutableLiveData<Long> utcOffsetUpdate = new MutableLiveData<>();
	public LiveData<Long> getUtcOffsetUpdate() {
		return utcOffsetUpdate;
	}
	public void notifyUtcOffsetUpdated(long offset) {
		utcOffsetUpdate.postValue(offset);
	}


    public HamRecorder hamRecorder;//用于录音的对象
    public FT8SignalListener ft8SignalListener;//用于监听FT8信号并解码的对象
    public FT8TransmitSignal ft8TransmitSignal; // transmit signal; null after onCleared()

    /** Null-safe: the signal is cleared with the ViewModel while observers may still run. */
    public boolean isTransmitAudioActive() {
        FT8TransmitSignal signal = ft8TransmitSignal;
        return signal != null && signal.isTransmitAudioActive();
    }
    public SpectrumListener spectrumListener;//用于画频谱的对象
    public boolean markMessage = true;//是否标记消息开关

    //控制电台的方式
    public OperationBand operationBand = null;
	private boolean BTisConnecting = false;  // 用於追踪當前BT連接狀態
	private boolean BT2isConnecting = false;  // 用於追踪當前BT連接狀態
	private boolean BTisDisConnecting = false;  // 用於追踪當前BT連接狀態

    private SWLQsoList swlQsoList = new SWLQsoList();//用于记录SWL的QSO对象，对SWL QSO做判断，防止重复。
	
	


    public MutableLiveData<ArrayList<CableSerialPort.SerialPort>> mutableSerialPorts = new MutableLiveData<>();
    private ArrayList<CableSerialPort.SerialPort> serialPorts;//串口列表
    public volatile BaseRig baseRig;//电台
	
    private final OnRigStateChanged onRigStateChanged = new OnRigStateChanged() {
	//private final OnRigStateChanged baseRigCallback = new OnRigStateChanged() {	
        @Override
        public void onDisconnected() {
            stopListening();
            confirmedNetworkSimplex = null;
            radioPanel.postValue(null);
            //与电台连接中断
			LogExt.d(TAG, getStringFromResource(R.string.disconnect_rig) +" " + GeneralVariables.btListen);
			
			if(GeneralVariables.btListen) {
				ToastMessage.show(getStringFromResource(R.string.disconnect_rig));
				//GeneralVariables.sendToSSE("⚠️與電台中斷連線");
				baseRig.SSE_disConnect(TAG ); //"⚠️與電台中斷連線
				GeneralVariables.btListen=false;
				//GeneralVariables.hasShownUsbSelectDialog=false;
			}
        }

        @Override
        public void onConnected() {
            //与电台建立连接
			//GeneralVariables.sendToSSE(TAG); //"ℹ️與電台連線 "
			
			// --- 防呆：baseRig 尚未初始化時避免 crash ---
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
                    || connectedRig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)
                queueRadioCommand(MainViewModel.this::applyMgmMode, false);
            refreshRadioPanel();
			baseRig.SSE_connect(TAG ); //"ℹ️與電台連線 "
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
					
            //当前频率:%s
            synchronized (dialUpdates) {
                if (spectrumGesture || spectrumTuning) {
                    spectrumTuning = true;
                    settledSpectrumDial = freq;
                    if (!spectrumGesture) scheduleSpectrumDialSettled();
                } else showFrequencyChange(freq);
            }
            //把频率的变化写回到全局变量中
            onOperatingFrequency(freq);
            GeneralVariables.btListen = true;
            if (!(baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)
                    && !(baseRig instanceof radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig)) refreshRadioPanel();

        }

        @Override
        public void onRunError(String message) {
			//GeneralVariables.sendToSSE("⚠️onRunError:" + message);
			//baseRig.SSE_show( TAG , "onRunError:" + message );
            //与电台通讯出现错误，
			LogExt.e(TAG , String.format(getStringFromResource(R.string.radio_communication_error),message ) );
                    
            ToastMessage.show(String.format(getStringFromResource(R.string.radio_communication_error)
                    , message));
			GeneralVariables.btListen=false;
        }
		
    };

    //发射信号用的消息列表
    //public ArrayList<Ft8Message> transmitMessages = new ArrayList<>();
    //public MutableLiveData<ArrayList<Ft8Message>> mutableTransmitMessages = new MutableLiveData<>();
    public MutableLiveData<Integer> mutableTransmitMessagesCount = new MutableLiveData<>();


    public volatile boolean deNoise = false;//在频谱中抑制噪声

    //*********日志查询需要的变量********************
    public boolean logListShowCallsign = false;//在日志查询列表的表现形式
    public String queryKey = "";//查询的关键字
    public int queryFilter = 0;//过滤，0全部，1，确认，2，未确认
    public MutableLiveData<Integer> mutableQueryFilter = new MutableLiveData<>();
    public ArrayList<QSLCallsignRecord> callsignRecords = new ArrayList<>();
    //public ArrayList<QSLRecordStr> qslRecords=new ArrayList<>();
    //********************************************
    //关注呼号的列表
    //public ArrayList<String> followCallsign = new ArrayList<>();


    //日志管理HTTP SERVER
    private  LogHttpServer httpServer;

    /**
     * 获取MainViewModel的实例，确保存在唯一的MainViewModel实例，该实例在APP的全部生存周期中。
     *
     * @param owner ViewModelStoreOwner 所有者，一般为Activity或Fragment。
     * @return MainViewModel 返回一个MainViewModel实例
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
     * MainViewModel的构造函数主要完成一下事情：
     * 1.创建与UTC同步的时钟，时钟是UtcTimer类，内核是用Timer和TimerTask实现的。回调函数是多线程的，要考虑线程安全的问题。
     * 2.创建Mutable型的解码消息列表。
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    //public MainViewModel() {
		

	/*
	public MainViewModel(@NonNull Application application) {
        super(application); // 一定要呼叫父類別建構子	
	*/
	
	private void initRecorderAndTimers() {
		// 目前你真正的初始化全都在 initAll()，先直接轉呼叫
		//initAll();
		new Handler(Looper.getMainLooper()).post(() -> {
			initAll();
		});
		
	}
	
	private void initAll() {
        if (cleared) return;
		//Context context = application.getApplicationContext();
        //获取配置信息。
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
				

        mutableIsDecoding.postValue(false);//解码状态
        //创录音对象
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

        // 建立用於顯示時間、UTC時間同步的計時器
        UiUtcClockTimer = new UtcTimer(1000, utc -> {
            timerSec.postValue(utc);
            mutableIsRecording.postValue(hamRecorder.isRunning());
            mutableHamRecordIsRunning.postValue(hamRecorder.isRunning());
        });
		
		
		//同步一下时间。microsoft的NTP服务器
        //UtcTimer.syncTime(null);
		
        UiUtcClockTimer.start();

        

        mutableFt8MessageList.setValue(ft8Messages);

        //创建监听对象，回调中的动作用于处理解码、发射、关注的呼号列表添加等操作
		if (ft8SignalListener != null) {
			ft8SignalListener.close();  // 停掉 timer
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

			// 解碼後
            @Override
            public void afterDecode(long utc, float time_sec, int sequential
                    , ArrayList<Ft8Message> messages, boolean isDeep) {
                if (GeneralVariables.phoneMode || messages.isEmpty()) {
                    onEarlyDecode(new ArrayList<>());
                    return;
                }
                for (Ft8Message message : messages) FT8ForegroundService.incomingCall(message);
                synchronized (ft8Messages) {
                    earlyFt8Messages.clear();
                    ft8Messages.addAll(messages);//添加消息到列表

				//Log.d(TAG, "!!!ft8Messages size: " + ft8Messages.size());
                GeneralVariables.deleteArrayListMore(ft8Messages);//删除多余的消息,FT8CN限定的可展示消息的总数量
				}
                mutableFt8MessageList.postValue(ft8Messages);//触发添加消息的动作，让界面能观察到
                mutableTimerOffset.postValue(time_sec);//本次时间偏移量

				if (ft8TransmitSignal != null) { // 增加判斷Null就不執行
					findIncludedCallsigns(messages);//查找符合条件的消息，放到呼叫列表中
				}
				
				// 

                // Keep display annotations out of the decoded reports list.
                currentMessages = new ArrayList<>(messages);

                // 發射模式中，把 TX 訊息加入瀑布圖顯示
                if (ft8TransmitSignal != null
                        && ft8TransmitSignal.isTransmitting()
                        && ft8TransmitSignal.getCurrentMessage() != null) {
                    if (currentMessages == null) {
                        currentMessages = new ArrayList<>();
                    }
                    currentMessages.add(ft8TransmitSignal.getCurrentMessage());
                }

                if (spectrumListener != null) spectrumListener.addMessages(currentMessages);

				int maxTransmitDelay = GeneralVariables.isFT4 ? 1500 : 2400; // FT4 發射為6秒，所以允許7.5-6=1.5秒 FT8發射為12.6秒，所以允選15-12.6=2.4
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
							ft8TransmitSignal.parseMessages(messages);//解析消息，并处理
						}
					else
						LogExt.e(TAG, "超過時間:"+ (timecost + GeneralVariables.pttDelay) );
					//	{
					//		// 超過呼叫時間
					//		ToastMessage.show("Over transmit limit!");
					//	}
															
				}
				
				
				

                if (isDeep) {
                    currentDecodeCount += messages.size();
                } else {
                    currentDecodeCount = messages.size();
                }

                mutableIsDecoding.postValue(false);//解码的状态，会触发频谱图中的标记动作


                getQTHRunnable.messages = messages;
				if (!getQTHThreadPool.isShutdown()) {
					getQTHThreadPool.execute(getQTHRunnable);//用线程池的方式查询归属地
				}

                //此变量也是告诉消息列表变化的
                mutable_Decoded_Counter.postValue(
                        currentDecodeCount);//告知界面消息的总数量

                if (GeneralVariables.saveSWLMessage) {
                    databaseOpr.writeMessage(messages);//把SWL消息写到数据库
                }
                //检查QSO of SWL,并保存到SWLQSOTable中的通联列表qsoList中
                if (GeneralVariables.saveSWL_QSO) {
                    // A locked copy: swipe-delete can shrink ft8Messages while this walks it by index.
                    ArrayList<Ft8Message> decoded;
                    synchronized (ft8Messages) { decoded = new ArrayList<>(ft8Messages); }
                    swlQsoList.findSwlQso(messages, decoded, new SWLQsoList.OnFoundSwlQso() {
                        @Override
                        public void doFound(QSLRecord record) {
                            databaseOpr.addSWL_QSO(record);//把SWL QSO保存到数据库
                            ToastMessage.show(record.swlQSOInfo());
                        }
                    });
                }
                //从列表中查找呼号和网格对应关系，并添加到表中
                getCallsignAndGrid(messages);
				
				
				// BV6LC
				//int frequency =  (int)GeneralVariables.band;        // 頻率
				String swVersion=GeneralVariables.VERSION;
				String myCallSign=GeneralVariables.myCallsign;
				String myGrid=GeneralVariables.getMyGrid();
				
				if(GeneralVariables.enablePskSpot){
				// 初始化 pskReport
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
						// 獲取呼號和其他資訊
						String fromCallsign = message.getCallsignFrom(); // 發送呼號 getCallsignTo
                        if (GeneralVariables.checkIsMyCallsign(fromCallsign)) continue;
						String toCallsign = message.getCallsignTo();     // 接收呼號
						//System.out.println(" ------------------ msg_frq:"+message.freq_hz+ " Freq:" +" gred:"+message.maidenGrid +" Band:" +message.band);
						
						String grid = message.getMaidenheadGrid(databaseOpr);
						String snr = message.getdB().replaceAll("[^\\d-]", "").trim(); // 移除非數字字符
						int snrInt = Integer.parseInt(snr);
						byte snrByte = (byte) snrInt;


						// 示例：將訊息內容輸出到日誌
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
					} // 如果是首次接收到就先上傳
				}
				
            }
        });
		
		ft8SignalListener.setOnDecodeTimingListener(costMs -> {
            lastDecodeAt = android.os.SystemClock.elapsedRealtime();
			decodeDurationMs.postValue(costMs);
		});



        ft8SignalListener.setOnWaveDataListener((duration, checkpointMs, onCheckpoint, onDone) -> {
            if (hasReceiveInput()) hamRecorder.getVoiceData(duration, true, checkpointMs, onCheckpoint, onDone);
        });

        ft8SignalListener.startListen(); 

        //频谱监听对象
        spectrumListener = new SpectrumListener(hamRecorder, () -> deNoise, this::hasReceiveInput);


        //创建发射对象，回调：发射前，发射后、QSL成功后。
        ft8TransmitSignal = new FT8TransmitSignal(databaseOpr, new OnDoTransmitted() {
            private boolean needControlSco() {//根据控制模式，确定是不是需要开启SCO
                if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
                    return false;
                }
                if (GeneralVariables.controlMode != ControlMode.CAT) {
                    return true;
                }
                return baseRig != null && !baseRig.supportWaveOverCAT();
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
                        baseRig.setPTT(true);
                    }));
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
                        try { baseRig.setPTT(false); }
                        catch (RuntimeException error) {
                            Log.e(TAG, "Could not release radio PTT", error);
                            ToastMessage.show("Could not release radio PTT: " + error.getMessage());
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
                awaitPtt(pttExecutor.submit(() -> { })); // a pending unkey clears the prepared plan
                return ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) rig)
                        .prepareForTransmit(receiveHz, audioHz);
            }

            @Override
            public void onPrestageDigibrig(long receiveHz, int audioHz) {
                BaseRig rig = baseRig;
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
                            //以线程池的方式执行网络数据包发送
                            final BaseRig rig = baseRig;
                            sendWaveDataThreadPool.execute(() -> { if (rig != null) rig.sendWaveData(msg); });
                        }
                    }
                }
            }

            //2023-08-16 由DS1UFX提交修改（基于0.9版），用于(tr)uSDX audio over cat的支持。
            @Override
            public boolean supportTransmitOverCAT() {
                if (GeneralVariables.controlMode != ControlMode.CAT) {
                    return false;
                }
                if (baseRig == null) {
                    return false;
                }
                if (!baseRig.isConnected() || !baseRig.supportWaveOverCAT()) {
                    return false;
                }
                return true;
            }

            @Override
            public void onTransmitOverCAT(Ft8Message msg) {//通过CAT发送音频消息
                if (!supportTransmitOverCAT()) {
                    return;
                }
                final BaseRig rig = baseRig;
                sendWaveDataThreadPool.execute(() -> { if (rig != null) rig.sendWaveData(msg); });
            }

        }, new OnTransmitSuccess() {//当通联成功时
            @Override
            public void doAfterTransmit(QSLRecord qslRecord) {
                databaseOpr.addQSL_Callsign(qslRecord);//两个操作，把呼号和QSL记录下来
				// 记录到第三方服务，耗时可能较长
				new Thread(new Runnable() {
					@Override
					public void run() {
						if (GeneralVariables.enableCloudlog){
							ThirdPartyService.UploadToCloudLog(qslRecord);
						}
						if (GeneralVariables.enableQRZ){
							ThirdPartyService.UploadToQRZ(qslRecord);
						}
					}
				}).start();
                if (qslRecord.getToCallsign() != null) {//把通联成功的分区加入到分区列表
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
            httpServer.start(30000); // 30秒 socket read timeout，避免手機瀏覽器上傳慢時被截斷（預設5秒）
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
     * 查找符合条件的消息，放到呼叫列表中
     *
     * @param messages 消息
     */
    private synchronized void findIncludedCallsigns(ArrayList<Ft8Message> messages) {
        LogExt.d(TAG, "findIncludedCallsigns: 查找关注的呼号");
		
		if (ft8TransmitSignal == null) return; // 避免中斷
		
		/*
        if (ft8TransmitSignal.isActivated() && ft8TransmitSignal.sequential != UtcTimer.getNowSequential()) {
            return;
        }*/
		
        int count = 0;
        for (Ft8Message msg : messages) {
            //与我的呼号有关，与关注的呼号有关
            //if (msg.getCallsignFrom().equals(GeneralVariables.myCallsign)
            if (GeneralVariables.checkIsMyCallsign(msg.getCallsignFrom()) 			//來自我自己呼叫的
                    //|| msg.getCallsignTo().equals(GeneralVariables.myCallsign)
                    || GeneralVariables.checkIsMyCallsign(msg.getCallsignTo()) 		//呼叫跟我有關
                    || GeneralVariables.callsignInFollow(msg.getCallsignFrom())		// 呼叫者是我關注的乎號
                    || (GeneralVariables.callsignInFollow(msg.getCallsignTo()) && (msg.getCallsignTo() != null))
                    //|| (GeneralVariables.autoFollowCQ && msg.checkIsCQ())) 			{//是CQ，并且允许关注CQ
					||  msg.checkIsCQ()) 											{//是CQ
                //看是不是通联成功的呼号的消息
                msg.isQSL_Callsign = GeneralVariables.checkQSLCallsign(msg.getCallsignFrom());
				msg.isFollow_Callsign = GeneralVariables.callsignInFollow(msg.getCallsignFrom());
				
                if (!GeneralVariables.checkIsExcludeCallsign(msg.callsignFrom)) {//不在排除呼号前缀的，才加入列表
                    count++;
                    synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(msg); }
                }
            }
        }
        GeneralVariables.deleteArrayListMore(GeneralVariables.transmitMessages);//删除多余的消息
        //mutableTransmitMessages.postValue(GeneralVariables.transmitMessages);
        mutableTransmitMessagesCount.postValue(count);
    }

    /**
     * 清除传输消息列表
     */
    public void clearTransmittingMessage() {
        synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.clear(); }
        mutableTransmitMessagesCount.postValue(0);
    }


    /**
     * 从消息列表中查找呼号和网格的对应关系
     *
     * @param messages 消息列表
     */
    private void getCallsignAndGrid(ArrayList<Ft8Message> messages) {
        for (Ft8Message msg : messages) {
            if (GeneralVariables.checkFun1(msg.extraInfo)) {//检查是不是网格
                //如果内存表中没有，或不一致，就写入数据库中
                if (!GeneralVariables.getCallsignHasGrid(msg.getCallsignFrom(), msg.maidenGrid)) {
                    databaseOpr.addCallsignQTH(msg.getCallsignFrom(), msg.maidenGrid);//写数据库
                }
                GeneralVariables.addCallsignAndGrid(msg.getCallsignFrom(), msg.maidenGrid);
            }
        }
    }

    /**
     * 清除消息列表
     */
    public void clearFt8MessageList() {
        synchronized (ft8Messages) {
            earlyFt8Messages.clear();
            ft8Messages.clear();
            if (spectrumListener != null) spectrumListener.setEarlyMessages(earlyFt8Messages);
        }
        mutable_Decoded_Counter.postValue(ft8Messages.size());
        mutableFt8MessageList.postValue(ft8Messages);
    }


    /**
     * 删除单个文件
     *
     * @param fileName 要删除的文件的文件名
     */
    public static void deleteFile(String fileName) {
        File file = new File(fileName);
        // 如果文件路径所对应的文件存在，并且是一个文件，则直接删除
        if (file.exists() && file.isFile()) {
            file.delete();
        }
    }

    /**
     * 向关注的呼号列表添加呼号
     *
     * @param callsign 呼号
     */
    public void addFollowCallsign(String callsign) {
        synchronized (GeneralVariables.followCallsign) {
            if (GeneralVariables.followCallsign.contains(callsign)) return;
            GeneralVariables.followCallsign.add(callsign);
        }
        databaseOpr.addFollowCallsign(callsign);
    }


    /**
     * 从数据库中获取关注的呼号列表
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
     * 设置操作载波频率。如果电台没有连接，就有操作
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
        return connector != null && connector.hasRecentAudio();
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

    public void requestReceiveMode(String mode) {
        String profile = GeneralVariables.phoneMode ? "phone" : "mgm";
        queueRadioCommand(rig -> {
            rig.setReceiveMode(mode);
            GeneralVariables.receiveContext.incrementAndGet();
            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
            application.getSharedPreferences("radio_modes", 0).edit().putString(profile, mode).apply();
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

        public boolean hasRadio() { return owner != null && owner.isConnected(); }

        public boolean sameSession(RadioPanelState other) {
            return other != null && owner == other.owner && backend == other.backend;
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
        if (owner != observedRadioOwner || observedRadio == null || observedRadio.rxVfo != state.rxVfo
                || observedRadio.rxHz != state.rxHz || !observedRadio.rxMode.equals(state.rxMode)) {
            GeneralVariables.receiveContext.incrementAndGet();
            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
        }
        GeneralVariables.receiveSideband = "LSB".equals(state.rxMode) || "PKTLSB".equals(state.rxMode) ? -1 : 1;
        observedRadioOwner = owner;
        observedRadio = state;
        if (owner.getFreq() != state.rxHz) owner.setFreq(state.rxHz);
        radioPanel.postValue(new RadioPanelState(state, rig.listVfos(), rig.canSetSplit(), false, txPolicy, owner, rig));
    }

    private void queueRadioCommand(RadioCommand command, boolean readOnly) {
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
                        command.run(rig);
                        if (owner instanceof radio.yl3ask.ft8yl.rigs.HamlibLocalRig)
                            ((radio.yl3ask.ft8yl.rigs.HamlibLocalRig) owner).setTxPolicy(txPolicy);
                        if (owner.getConnector() instanceof radio.yl3ask.ft8yl.digibrig.DigibrigConnector)
                            ((radio.yl3ask.ft8yl.digibrig.DigibrigConnector) owner.getConnector()).setTxPolicy(txPolicy);
                    }
                    publishRadio(owner, rig);
                }
            } catch (java.io.IOException | RuntimeException error) {
                if (owner == baseRig && !readOnly) {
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
            spectrumTuning = false;
            spectrumDialPreview.setValue(0L);
            if (settledSpectrumDial > 0) {
                String dial = radio.yl3ask.ft8yl.radio.DialFrequency.format(settledSpectrumDial) + " MHz";
                ToastMessage.showFrequency(application.getString(R.string.spectrum_rx_tuned, dial));
            }
            settledSpectrumDial = 0;
        }
    }

    public void requestSpectrumDial(RadioPanelState panel, boolean tx, long hz) {
        if (cleared || hz <= 0 || panel == null || panel.owner == null) return;
        synchronized (dialUpdates) {
            if (spectrumGesture && !tx) {
                spectrumTuning = true;
                if (Looper.myLooper() == Looper.getMainLooper()) spectrumDialPreview.setValue(hz);
                else spectrumDialPreview.postValue(hz);
            }
            scheduleDial(dialUpdates.offer(new DialRequest(panel, tx, hz),
                    android.os.SystemClock.elapsedRealtime()));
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
                    settledSpectrumDial = 0;
                    spectrumDialPreview.postValue(0L);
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
                if (current.split != RadioController.Split.ON || current.txVfo == 0)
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

    public void configureRadioUsbMode() {
        boolean digital = application.getSharedPreferences(
                radio.yl3ask.ft8yl.digibrig.HamlibModels.PREFERENCES, 0)
                .getBoolean(radio.yl3ask.ft8yl.digibrig.HamlibModels.DIGITAL_MODE, true);
        queueRadioCommand(rig -> {
            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
            rig.setUsbMode(digital);
        }, false);
    }

    public void selectReceiveVfo(long vfo) {
        queueRadioCommand(rig -> {
            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
            rig.selectVfo(vfo);
        }, false);
    }

    public void requestSplit(boolean enabled, long txVfo) {
        queueRadioCommand(rig -> rig.setSplit(enabled, txVfo), false);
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

    public void setTxPolicy(RadioController.Policy value) {
        if (isTransmitAudioActive()) return;
        queueRadioCommand(rig -> txPolicy = value, false);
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
            onOperatingFrequency(hz);
            setOperationBand();
        }
    }

    /** Called with a frequency the radio confirmed (or chosen offline); only that is restored on the next start. */
    private void onOperatingFrequency(long hz) {
        if (GeneralVariables.band != hz) {
            GeneralVariables.receiveContext.incrementAndGet();
            if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
            databaseOpr.writeConfig("bandFreq", String.valueOf(hz), null);
        }
        GeneralVariables.band = hz;
        GeneralVariables.bandListIndex = OperationBand.getIndexByFreq(hz, GeneralVariables.isFT4);
        GeneralVariables.mutableBandChange.postValue(GeneralVariables.bandListIndex);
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
        catch (java.io.IOException error) { ToastMessage.show("Could not set " + mode + ": " + error.getMessage()); }
    }

    public void setCivAddress() {
        if (baseRig != null) {
            baseRig.setCivAddress(GeneralVariables.civAddress);
        }
    }

    public void setControlMode() {
		
        if (baseRig != null) {
			if(GeneralVariables.controlMode == ControlMode.VOX) // 如果切到VOX則切斷電台連線
				disconnectRig(); 
			else
			    baseRig.setControlMode(GeneralVariables.controlMode);
        }
    }

	
	
	
	



    /**
     * 通过USB连接电台
     *
     * @param context context
     * @param port    串口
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
        rig.setTxPolicy(txPolicy);
        baseRig = rig;
        CableConnector connector = new CableConnector(context, port, GeneralVariables.baudRate,
                GeneralVariables.controlMode, rig);
        rig.attachTransport(connector);
        hamRecorder.setDataFromMic();
        connector.connect();
    }

	//BV6LC Close USB
	public synchronized void releaseConnector() {
		if (baseRig != null) {
			if (baseRig.getConnector() != null) {
                baseRig.onDisconnecting();
				baseRig.getConnector().disconnect();
                baseRig.attachExclusiveConnector(null);
			}
			//baseRig = null;
		}
	}
	
	public synchronized void disconnectRig() {
        networkAudioGeneration.incrementAndGet(); // drop late audio from the old connector
        stopListening();
        confirmedNetworkSimplex = null;
        radioPanel.postValue(null);
        if (ft8SignalListener != null) ft8SignalListener.invalidateDsp();
		LogExt.d(TAG, "### disconnectRig() called");
		// 印出呼叫堆疊
		LogExt.d(TAG, "======================"+Log.getStackTraceString(new Exception("Stack Trace")));
		try {
			if (baseRig != null) {
				LogExt.d(TAG, "# baseRig != null: " + baseRig.getClass().getSimpleName());
				baseRig.onDisconnecting();
				if (baseRig.getConnector() != null) {
					baseRig.getConnector().disconnect();  // CableConnector 負責把 SerialPort 關閉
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
	
	

	public void connectBluetoothRig(Context context, String btname) { // 如果傳入BT名稱，則先找到Device後，叫用下一段程式連線藍牙
		
		if (btname == null || btname.isEmpty()) {
			LogExt.e(TAG, "connectBluetoothRig: btname is null or empty, skip");
			return;
		}
		
		//BV6LC 2025/5/30

	
	
		BluetoothAdapter bluetoothAdapter;
		bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
		// 檢查權限是否已授予
		if (ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
			// 提示需要授權
			ToastMessage.show("Bluetooth permission is required.");
			return;
		}
		if (bluetoothAdapter == null) {
            return;
        }
		// 由手機藍牙清單逐一尋找
		for (BluetoothDevice device : bluetoothAdapter.getBondedDevices()) {
			//if (device.getName().equals(btname) ) {
			if ( Objects.equals(btname, device.getName()) ) {	// 避免NULL
				connectBluetoothRig(context,device);
				//continue; // 找到則連線並完成
				return ; // 改成找到就結束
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
        rig.setTxPolicy(txPolicy);
        baseRig = rig;
        BluetoothRigConnector connector = new BluetoothRigConnector(context, device.getAddress(), GeneralVariables.controlMode);
        rig.attachTransport(connector);
        hamRecorder.setDataFromMic();
    }

    /**
     * 以网络方式连接到ICOM、协谷X6100系列电台
     * @param wifiRig ICom,XieGu Wifi模式的电台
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
                                if (ft8TransmitSignal != null) ft8TransmitSignal.prestageDigibrig();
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

        GeneralVariables.controlMode = ControlMode.CAT;//网络控制模式
        //目前Icom与协谷x6100共用同一种连接器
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
        connectRig();//给baseRig赋值
        if (!networkRigReady(iComWifiConnector)) return;

        baseRig.setControlMode(GeneralVariables.controlMode);
        baseRig.setOnRigStateChanged(onRigStateChanged);
        baseRig.setConnector(iComWifiConnector);

        new Handler().postDelayed(new Runnable() {//蓝牙连接是需要时间的，等2秒再设置频率
            @Override
            public void run() {
                if (baseRig != null) baseRig.readFreqFromRig();
            }
        }, 1000);
    }

    /**
     * 连接到flexRadio
     *
     * @param context   context
     * @param flexRadio flexRadio对象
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
        GeneralVariables.controlMode = ControlMode.CAT;//网络控制模式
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
        new Handler().postDelayed(new Runnable() {//连接是需要时间的，等2秒再设置频率
            @Override
            public void run() {
                if (baseRig != null) baseRig.readFreqFromRig();
            }
        }, 3000);
    }

    /**
     * 连接到协谷Radio
     *
     * @param context   context
     * @param xieguRadio X6100Radio对象
     */
    public void connectXieguRadioRig(Context context, X6100Radio xieguRadio) {
        disconnectRig();
        long audioGeneration = networkAudioGeneration.get();
        GeneralVariables.controlMode = ControlMode.CAT;//网络控制模式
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
        //接收电台发回的数据
        xieguRadio.setOnReceiveDataListener(new X6100Radio.OnReceiveDataListener() {
            @Override
            public void onDataReceive(byte[] data) {
                baseRig.onReceiveData(data);
            }
        });


        baseRig.setOnRigStateChanged(onRigStateChanged);
        baseRig.setConnector(xieguConnector);

        new Handler().postDelayed(new Runnable() {//连接是需要时间的，等2秒再设置频率
            @Override
            public void run() {
                if (baseRig != null) baseRig.readFreqFromRig();
            }
        }, 3000);
    }


    /**
     * 根据指令集创建不同型号的电台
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
        //此处判断是用什么类型的电台，ICOM,YAESU 2,YAESU 3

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
            if (GeneralVariables.controlMode != ControlMode.CAT || baseRig == null
                    || !baseRig.supportWaveOverCAT()) {
                hamRecorder.setDataFromMic();
            } else {
                hamRecorder.setDataFromLan();
            }
        }

        mutableIsFlexRadio.postValue(GeneralVariables.instructionSet == InstructionSet.FLEX_NETWORK);
        mutableIsXieguRadio.postValue(GeneralVariables.instructionSet == InstructionSet.XIEGU_6100_FT8CNS);

    }


    /**
     * 检察电台是否处于连接状态,两种情况：rigBaseClass没建立，串口没连接成功
     *
     * @return 是否连接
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
     * 获取串口设备列表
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
			mutableSerialPorts.postValue(new ArrayList<>()); // 傳回空列表避免UI掛掉
		}
		
		
		
    }


    public void startSco() {
        AudioManager audioManager = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return;
        if (!audioManager.isBluetoothScoAvailableOffCall()) {
            //蓝牙设备不支持录音
            ToastMessage.show(getStringFromResource(R.string.does_not_support_recording));
            return;
        }
        audioManager.setBluetoothScoOn(true);
        audioManager.startBluetoothSco();//71毫秒
        audioManager.setSpeakerphoneOn(false);//进入耳机模式
    }

    public void stopSco() {
        AudioManager audioManager = (AudioManager) getContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return;
        if (audioManager.isBluetoothScoOn()) {
            audioManager.setBluetoothScoOn(false);
            audioManager.stopBluetoothSco();
            audioManager.setSpeakerphoneOn(true);//退出耳机模式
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
            //蓝牙设备不支持录音
            ToastMessage.show(getStringFromResource(R.string.does_not_support_recording));
        }

        /*
        播放音乐的对应的就是MODE_NORMAL, 如果使用外放播则调用audioManager.setSpeakerphoneOn(true)即可.
        若使用耳机和听筒,则需要先设置模式为MODE_IN_CALL(3.0以前)或MODE_IN_COMMUNICATION(3.0以后).
         */
		/*
        audioManager.setMode(AudioManager.MODE_NORMAL);//178毫秒
        audioManager.setBluetoothScoOn(true);
        audioManager.stopBluetoothSco();
        audioManager.startBluetoothSco();//71毫秒
        audioManager.setSpeakerphoneOn(false);//进入耳机模式
		*/
		// 設定為通話模式，以便準備 Bluetooth SCO 使用的音訊環境
		//audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
		audioManager.setMode(AudioManager.MODE_NORMAL);
		// 停止可能已經開啟的 Bluetooth SCO
		audioManager.stopBluetoothSco();
		audioManager.setBluetoothScoOn(true);  // 設置 SCO 可用
		audioManager.startBluetoothSco();      // 啟動 SCO 連接
		// 使用 Handler 延遲 200 毫秒後執行其他操作
		new Handler().postDelayed(() -> {
			// 延遲後確保揚聲器關閉，進入耳機模式
			audioManager.setSpeakerphoneOn(false);
			// 其他可能的操作
		}, 500); // 延遲 500 毫秒
		// 確保揚聲器關閉，進入耳機模式
        //audioManager.setSpeakerphoneOn(false);
		
        //进入到蓝牙耳机模式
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
		// 停止 Bluetooth SCO
		if (audioManager.isBluetoothScoOn()) { //切換模式時，必須先停止 Bluetooth SCO 音訊傳輸，然後再設定為正常模式。順序很重要，否則可能會導致無法成功切換：
			audioManager.stopBluetoothSco();
			audioManager.setBluetoothScoOn(false);
		}
		// 切換模式到正常模式
		//audioManager.setMode(AudioManager.MODE_NORMAL);
		//audioManager.setSpeakerphoneOn(true); // 重新開啟手機的擴音器 //退出耳机模式
		// 使用 Handler 延遲 200 毫秒，確保 SCO 完全停止
		new Handler().postDelayed(() -> {
			// 切換回正常模式
			audioManager.setMode(AudioManager.MODE_NORMAL);
		}, 5000); // 延遲 200 毫秒
				new Handler().postDelayed(() -> {
			// 切換回正常模式
			audioManager.setSpeakerphoneOn(true); // 重新開啟手機的擴音器，退出耳機模式
		}, 5000); // 延遲 200 毫秒

        //离开蓝牙耳机模式
		if(GeneralVariables.controlMode == ControlMode.CAT && GeneralVariables.connectMode==ConnectMode.BLUE_TOOTH) // 如果是藍芽模式才顯示
			ToastMessage.show(getStringFromResource(R.string.bluetooth_Headset_mode_cancelled));
		//GeneralVariables.btListen = false;
		BTisDisConnecting=false;
    }


    /**
     * 查询蓝牙是否连接
     *
     * @return 是否
     */
    @SuppressLint("MissingPermission")
    public boolean isBTConnected() {
        BluetoothAdapter blueAdapter = BluetoothAdapter.getDefaultAdapter();
        if (blueAdapter == null) return false;

        //蓝牙头戴式耳机，支持语音输入输出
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
    * 設定電台時間 BV6LC
    */
    public void setRigTime(String timeStr) { // 135532 13:55:32
        if (!isRigConnected()) {
			//ToastMessage.show("!isRigConnected");
            return;
        }

        //先设置上边带，再设置频率
        //baseRig.setUsbModeToRig();//设置上边带

        //此处延迟1秒发送第二个指令，是防止协谷X6100断开连接的问题
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {

                baseRig.setTimeToRig(timeStr);//設定電台時間
                //baseRig.setFreqToRig();
            }
        }, 800);
    }
	
	
	/** Waits for a PTT task without giving up on interrupt: the caller must know whether the radio was keyed. */
	private static void awaitPtt(java.util.concurrent.Future<?> task) {
		boolean interrupted = false;
		try {
			while (true) {
				try {
					task.get();
					return;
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
		//1. 停掉解码监听，不再触发 afterDecode()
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
		// 停掉 UtcTimer，內部會取消所有 Timer/TimerTask & ExecutorService
		if (UiUtcClockTimer != null) {
			UiUtcClockTimer.stop();
			UiUtcClockTimer = null;
		}
		
		if (httpServer != null) {
			httpServer.stop();       // 停掉 NanoHTTPD 监听线程
			httpServer = null;       // 丢掉引用
		}

	}
	
	private MutableLiveData<Boolean> usbDeviceRefreshEvent = new MutableLiveData<>();
	public LiveData<Boolean> getUsbDeviceRefreshEvent() {
		Log.d(TAG, "====== getUsbDeviceRefreshEvent=============");
		return usbDeviceRefreshEvent;
	}
	public void triggerUsbDeviceRefresh() {
		usbDeviceRefreshEvent.postValue(true);
	}
	
	
	
	
	public void syncTimeWithGpsOrNetwork(Context context, Activity activity, Runnable onSuccess, Consumer<String> onError) {
		// 檢查定位權限
		if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
				!= PackageManager.PERMISSION_GRANTED) {
			ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
		}

		LocationManager locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
		boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);

		AtomicBoolean finished = new AtomicBoolean(false);
		DatagramSocket[] udpSocketRef = { null };
		LocationListener[] gpsListenerRef = { null };

		// ── NTP fallback：GPS timeout 或兩者都失敗時執行 ──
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

		// ① UDP GPRMC：永遠 3 秒 timeout，與 Android GPS 競速
		udpSocketRef[0] = GprmcUdpReceiver.receiveOnce(10100, 3000, new GprmcUdpReceiver.Callback() {
			@Override
			public void onSuccess(long gpsTimeMs, double lat, double lng) {
				if (!finished.compareAndSet(false, true)) return;
				handler.removeCallbacks(fallbackToNtp);
				// 取消 Android GPS（需在 main thread）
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
				if ("Cancelled".equals(reason)) return; // 被 GPS 取消，正常退出
				// GPS 不可用時 UDP 失敗直接 NTP；GPS 可用時讓 GPS handler timeout 決定
				if (!gpsEnabled) fallbackToNtp.run();
			}
		});

		// ② Android GPS：與 UDP 同時啟動，只在 GPS 可用時
		if (gpsEnabled) {
			LocationListener listener = new LocationListener() {
				@Override
				public void onLocationChanged(@NonNull Location location) {
					long gpsTime1 = getAccurateGpsUtcTime(location);
					if (gpsTime1 <= 0) { fallbackToNtp.run(); return; }
					if (!finished.compareAndSet(false, true)) return;
					handler.removeCallbacks(fallbackToNtp);
					locationManager.removeUpdates(this);
					// 取消 UDP socket
					DatagramSocket s = udpSocketRef[0];
					if (s != null && !s.isClosed()) s.close();

					int trueDelay = (int)(gpsTime1 - System.currentTimeMillis());
					double lat = location.getLatitude();
					double lng = location.getLongitude();

					// 顯示 GPS 時間 toast（保留原有格式）
					SimpleDateFormat sdf    = new SimpleDateFormat("HH:mm:ss");
					SimpleDateFormat sdfQmx = new SimpleDateFormat("HHmmss");
					Date date = new Date(location.getTime());
					ToastMessage.show("GPS UTC Time: " + sdf.format(date));
					setRigTime(sdfQmx.format(date));

					applyGpsSyncResult(trueDelay, lat, lng, onSuccess);
				}

				@Override
				public void onStatusChanged(String provider, int status, Bundle extras) {
					// Android 8 以後已廢棄，保留以避免 AbstractMethodError
				}
			};
			gpsListenerRef[0] = listener;
			locationManager.requestSingleUpdate(LocationManager.GPS_PROVIDER, listener, Looper.getMainLooper());
			handler.postDelayed(fallbackToNtp, 10_000);
		}
	}

	/**
	 * 套用 GPS/GPRMC 時間同步結果：更新 UtcTimer、更新 GRID、顯示偏差 toast。
	 * 可從任意執行緒呼叫（toast/LiveData 內部已保證 thread-safe）。
	 */
	private void applyGpsSyncResult(int trueDelay, double lat, double lng, Runnable onSuccess) {
		UtcTimer.setTotalDelay(trueDelay);
		int slotMs = GeneralVariables.isFT4
				? FT8Common.FT4_SLOT_TIME_MILLISECOND
				: FT8Common.FT8_SLOT_TIME_MILLISECOND;
		UtcTimer.ChgsyncTime(trueDelay % slotMs);

		// 若有有效經緯度則更新 GRID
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

	/** 顯示時間同步偏差 toast（偏快／偏慢／準確） */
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
	 * 使用 GPS fix + monotonic clock 推算「現在」的精準 UTC 時間
	 * 適合 FT8 / FT4 slot 對齊
	 *
	 * @return UTC millis，若不可用回傳 -1
	 */
	public static long getAccurateGpsUtcTime(Location location) {
		if (location == null) return -1;

		// elapsedRealtimeNanos 是 API 17+ 才有
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1) {
			return -1;
		}

	    long gpsFixUtcMillis = location.getTime(); // ⭐ 真 GPS UTC
		long gpsFixElapsedNanos = location.getElapsedRealtimeNanos();
		long nowElapsedNanos = SystemClock.elapsedRealtimeNanos();

		long deltaMillis =
				(nowElapsedNanos - gpsFixElapsedNanos) / 1_000_000L;

		return gpsFixUtcMillis + deltaMillis;
	}
	
	
	public void restartAllTimersIfNeeded(int offsetMs) {
		// 門檻值：避免小抖動一直重啟
		if (Math.abs(offsetMs) < 200) {
			LogExt.i("MainViewModel", "⏱ offset " + offsetMs + "ms，略過 Timer 重啟");
			return;
		}

		LogExt.d("MainViewModel", "🔄 offset=" + offsetMs + "ms，重啟所有 Timer");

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
		isReady.postValue(true); // ✅ 我真的好了
	}
		
	
	
	public boolean isSpectrumRunning() {
        return spectrumRunning;
    }

    public void markSpectrumStarted() {
        Log.d("SpectrumOwner", "Spectrum marked as STARTED");
        spectrumRunning = true;
    }

    public void markSpectrumStopped() {
        Log.d("SpectrumOwner", "Spectrum marked as STOPPED");
        spectrumRunning = false;
    }
	
	
	
	
	
	
}
