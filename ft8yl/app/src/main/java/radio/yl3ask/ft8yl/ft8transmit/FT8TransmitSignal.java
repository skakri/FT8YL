package radio.yl3ask.ft8yl.ft8transmit;

import radio.yl3ask.ft8yl.RadioState;

import radio.yl3ask.ft8yl.settings.Settings;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * Transmit-related class, including the automatic QSO sequencing logic.
 * @author BGY70Z
 * @date 2023-03-20
 * @author BV6LC 
 * @date 2025-10-07
 * Automatic QSO handling after transmit and decode
 * @author BV6LC
  */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;

import android.util.Log;
import radio.yl3ask.ft8yl.LogExt;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import radio.yl3ask.ft8yl.log.QSLRecord;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.OnUtcTimer;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;

import java.util.ArrayList;
import java.util.Map;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import java.util.List;

import android.os.Handler;
import android.os.Looper;


public class FT8TransmitSignal {
    private static final String TAG = "FT8TransmitSignal";

    private boolean transmitFreeText = false;
    private String freeText = "FREE TEXT";

	private volatile Ft8Message currentMessage; //current message
	
    private final DatabaseOpr databaseOpr;
    // One session owns the queue and the target. A selection invalidates lookups still in flight.
    private final Object qsoLock = new Object();
    private final CandidateQueue candidates = new CandidateQueue();
    private final List<String> failed = new ArrayList<>();
    private long selection;
    private boolean forceOnce;
    private int noReplyCount;
    private volatile TransmitCallsign toCallsign;

    public int noReplyCount() {
        synchronized (qsoLock) { return noReplyCount; }
    }

    int waitingCount() {
        synchronized (qsoLock) { return candidates.size(); }
    }

    boolean hasFailed(String station) {
        synchronized (qsoLock) { return failed.contains(station); }
    }

    public void hideCallsign(String station) {
        synchronized (qsoLock) {
            GeneralVariables.hideCallsign(station);
            candidates.remove(station);
        }
    }

    private final MutableLiveData<TransmitCallsign> mutableToCallsignWriter = new MutableLiveData<>();

    public final LiveData<TransmitCallsign> mutableToCallsign = mutableToCallsignWriter;

    private volatile int functionOrder = 6;
    private final MutableLiveData<Integer> mutableFunctionOrderWriter = new MutableLiveData<>();//changes of the message order
    public final LiveData<Integer> mutableFunctionOrder = mutableFunctionOrderWriter;
    private volatile boolean activated = false;//whether transmitting is enabled
    private final MutableLiveData<Boolean> mutableIsActivatedWriter = new MutableLiveData<>();
    public final LiveData<Boolean> mutableIsActivated = mutableIsActivatedWriter;
    public volatile int sequential;//transmit sequence (slot)
    private final MutableLiveData<Integer> mutableSequentialWriter = new MutableLiveData<>();
    public final LiveData<Integer> mutableSequential = mutableSequentialWriter;
	
	// audio frequency for this transmission (not written back to settings)
	private volatile float currentTxFrequency = -1;
	/** The tone actually used: the base frequency, or the other station's when following it. */
	private final MutableLiveData<Float> mutableTxFrequencyWriter = new MutableLiveData<>();
	public final LiveData<Float> mutableTxFrequency = mutableTxFrequencyWriter;

	/** The station being worked when the operator last set the tone; its frequency is not followed. */
	private volatile String toneSetFor;

	private boolean followsStation(TransmitCallsign target, Settings slotSettings) {
		return slotSettings.synFrequency && target != null && target.frequency > 0
				&& !java.util.Objects.equals(target.callsign, toneSetFor);
	}

	/** Sent through the radio's split or Fake It's moved dial, rather than plain simplex. */
	private static boolean usesSplit(radio.yl3ask.ft8yl.radio.RadioController.Plan plan) {
		return plan != null && (plan.policy == radio.yl3ask.ft8yl.radio.RadioController.Policy.FAKE_IT
				|| plan.state.split == radio.yl3ask.ft8yl.radio.RadioController.Split.ON);
	}

	private void useTxFrequency(float hz) {
		currentTxFrequency = hz;
		mutableTxFrequencyWriter.postValue(hz);
	}

    private volatile boolean isTransmitting = false;
    private volatile int transmitPercent = -1;

    /** Audio sent or played for this transmission, when the output reports it. */
    public int getTransmitPercent() { return transmitPercent; }
    private final Object digibrigTxLock = new Object();
    private final PreparedWaveforms preparedWaveforms = new PreparedWaveforms();
    private Thread digibrigTxThread;
    /** The worker setTransmitting(false) interrupted; a replacement waits for it to release PTT. */
    private Thread cancelledTxThread;
    private final MutableLiveData<Boolean> mutableIsTransmittingWriter = new MutableLiveData<>();//whether transmitting
    public final LiveData<Boolean> mutableIsTransmitting = mutableIsTransmittingWriter;
    private final MutableLiveData<String> mutableTransmittingMessageWriter = new MutableLiveData<>();//current message content
    public final LiveData<String> mutableTransmittingMessage = mutableTransmittingMessageWriter;

    //public MutableLiveData<Integer> currentOrder = new MutableLiveData<>();//current message to transmit

    //********************************************
    //the fields below are used for saving the QSL
    private long messageStartTime = 0;//message start time
    private QsoExchange exchange = newExchange();
    private Long lastTransmitFrequency;
    private boolean saveQso;

    private final OnTransmitSuccess onTransmitSuccess;//usually used to save QSL data


    //keep these as fields, not locals, so playback is not cut off
    private AudioAttributes attributes = null;
    private AudioFormat myFormat = null;
    private volatile AudioTrack audioTrack = null;
    /** Bumped by every playback and by Stop, so a stale end-of-playback timer cannot unkey a later one. */
    private final java.util.concurrent.atomic.AtomicInteger playbackId = new java.util.concurrent.atomic.AtomicInteger();

    public UtcTimer transmitSlotTimer;
	private int timerSlotLen;


    public ArrayList<FunctionOfTransmit> functionList = new ArrayList<>();
    private final MutableLiveData<ArrayList<FunctionOfTransmit>> mutableFunctionsWriter = new MutableLiveData<>();
    public final LiveData<ArrayList<FunctionOfTransmit>> mutableFunctions = mutableFunctionsWriter;
	
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	
	private final QsoSequencer sequencer = new QsoSequencer();

    private volatile FinalMessageCompletion.Reply lastFinal;
    private volatile FinalMessageCompletion.Reply selectedRetry;

    private final OnDoTransmitted onDoTransmitted;//usually used to turn PTT on/off
    
	
	//private final ExecutorService doTransmitThreadPool = Executors.newCachedThreadPool(); limit to 2 threads to avoid excessive memory use
	private final ExecutorService doTransmitThreadPool = Executors.newFixedThreadPool(2);

    private final RadioState session = RadioState.current();


    // Transmit audio level, 0 to 1; the session pushes each saved change here.
    private volatile float volume = 0.8f;

    public void setVolume(float level) {
        volume = level;
        AudioTrack track = audioTrack;
        if (track != null) track.setVolume(level);
    }

    private final Observer<Float> powerObserver = power -> {
        if (power != null && currentMessage != null && power > 0) {
            mutableTransmittingMessageWriter.postValue(String.format(" (%.0fHz) %s (%.1fw)",
                    currentTxFrequency, currentMessage.getMessageText(), power / 10.0f));
        }
    };

    /**
     * Constructor of the transmit module. Takes two callbacks: one around transmission (two actions, PTT on/off), and one on success (to save the QSL).
     *
     * @param databaseOpr       database
     * @param doTransmitted     callback before/after transmitting
     * @param onTransmitSuccess callback on successful transmission
     */
    public FT8TransmitSignal(DatabaseOpr databaseOpr
            , OnDoTransmitted doTransmitted, OnTransmitSuccess onTransmitSuccess) {
        this.onDoTransmitted = doTransmitted;//event for turning PTT on/off
        this.onTransmitSuccess = onTransmitSuccess;//event for saving the QSL
        this.databaseOpr = databaseOpr;

        setTransmitting(false);
        setActivated(false);


        GeneralVariables.mutablePower.observeForever(powerObserver);

        restartTimer(); // create a 7.5 s or 15 s timer depending on isFT4
    }
	

    /**
     * Transmit immediately
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    public void transmitNow() {
        if (preferences().myCallsign.length() < 3) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.callsign_error));
            return;
        }
        ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.adjust_call_target)
                , toCallsign.callsign));

        //reset the signal-report fields
		
		RadioState state = RadioState.current();
		boolean ft4 = state.isFT4;
		long now = UtcTimer.getSystemTime();

        if (UtcTimer.sequential(now, ft4) == sequential) {
			long slotOffset = now % slotMs(ft4);
            if (slotOffset < latestStartMs(ft4)) {
                setTransmitting(false);
                doTransmit(state);
            } else {
				ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.tx_skip_slot_timeout), slotOffset));
				LogExt.d(TAG, "transmitNow() skipped: slot offset " + slotOffset + "ms");
				GeneralVariables.log(TAG, "TX skipped: slot offset " + slotOffset + "ms (>2500ms)");
			}
        }
		else
		{
			ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.tx_skip_wrong_sequence), UtcTimer.getNowSequential(), sequential));
			LogExt.d(TAG, "transmitNow() skipped: utc="+ UtcTimer.getNowSequential() + " Seq="+sequential );
			GeneralVariables.log(TAG, "TX skipped: wrong slot (now=" + UtcTimer.getNowSequential() + " need=" + sequential + ")");
		}
    }

    //transmit the signal
    //@RequiresApi(api = Build.VERSION_CODES.N)
    public void doTransmit() {
        doTransmit(RadioState.current());
    }

    private void doTransmit(RadioState state) {
        if (!session.sameSession(state) || !state.isCurrent() || state.phoneMode) return;
        //if (!activated) { if already transmitting, don't run again, to avoid OOM
		
		mutableSequentialWriter.postValue(sequential);//notify the transmit sequence changed
		
		if (!activated) {
			ToastMessage.show(GeneralVariables.getStringFromResource(R.string.tx_skip_not_activated));
			LogExt.d(TAG, "doTransmit() skipped: activated=false");
			GeneralVariables.log(TAG, "TX skipped: transmit not enabled (activated=false)");
            return;
        }
		if (isTransmitting) {
			ToastMessage.show("TX skipped: the previous transmission has not finished");
			LogExt.d(TAG, "doTransmit() skipped: isTransmitting=true");
			GeneralVariables.log(TAG, "TX skipped: the previous transmission has not finished (isTransmitting=true)");
            return;
        }
        synchronized (qsoLock) {
            if (selectedRetry != null && !eligibleRetry(selectedRetry, preferences().noReplyLimit)) {
                resetCqLocked();
                return;
            }
        }
        //check for blacklisted frequencies (WSPR-2); frequency = rig frequency + audio frequency
        if ((onDoTransmitted == null || !onDoTransmitted.validatesTransmitRf())
                && BaseRigOperation.checkIsWSPR2(
                state.band + Math.round(GeneralVariables.getBaseFrequency()))) {
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.use_wspr2_error)
                    , BaseRigOperation.getFrequencyAllInfo(state.band)));
            setActivated(false);
            return;
        }
        
		
        doTransmitThreadPool.execute(new DoTransmitRunnable(this, state));
		
        mutableFunctionsWriter.postValue(functionList);
    }

    public void replyTo(Ft8Message msg) {
        synchronized (qsoLock) {
            selectLocked(msg.getFromCallTransmitCallsign(), -1, msg.extraInfo);
            if (matchesExchange(msg) && GeneralVariables.checkIsMyCallsign(msg.getCallsignTo())) exchange.heard(msg.extraInfo);
        }
        prestageDigibrig();
    }

    public void setTransmit(TransmitCallsign target, int order, String grid) {
        if (target == null) return;
        synchronized (qsoLock) {
            selectLocked(target, order, grid);
        }
        prestageDigibrig();
    }

    private void selectLocked(TransmitCallsign target, int order, String extraInfo) {
        selection++;
        noReplyCount = 0;
        forceOnce = false;
        messageStartTime = 0;
        resetTargetReport();
        if (!isCQ(target.callsign)) candidates.remove(target.callsign);
        toCallsign = target;
        if (order == -1) {
            order = GeneralVariables.checkFunOrderByExtraInfo(extraInfo) + 1;
            if (order == 6) order = 1;
        }
        functionOrder = order;
        updateTxFrequencyForCurrentState();
        mutableToCallsignWriter.postValue(target);
        mutableSequentialWriter.postValue(sequential);
        generateFun();
        mutableFunctionOrderWriter.postValue(order);
    }

    @SuppressLint("DefaultLocale")
    public void setBaseFrequency(float freq) {
        // The operator's choice applies now, and wins over following the current station.
        TransmitCallsign target = toCallsign;
        toneSetFor = target == null ? null : target.callsign;
        useTxFrequency(freq);
        prestageDigibrig();
        GeneralVariables.setBaseFrequency(freq);
        //write to the data
        databaseOpr.writeConfig("freq", String.format("%.0f", freq), null);
    }

    /**
     * Build the message for the given message number
     *
     * @param order message number
     * @return FT8 message
     */
	 
    public Ft8Message getFunctionCommand(int order) {
        return getFunctionCommand(order, preferences());
    }

    private Ft8Message getFunctionCommand(int order, Settings slotSettings) {
        synchronized (qsoLock) {
            if (toCallsign == null || toCallsign.callsign == null)
                return new Ft8Message("CQ", slotSettings.myCallsign, slotSettings.grid4());
            return getFunctionCommand(order, toCallsign.callsign, slotSettings);
        }
    }

    private Ft8Message getFunctionCommand(int order, String toCallsignStr, Settings slotSettings) {
        switch (order) {
            //transmit mode 1, BG7YOY BG7YOZ OL50
            case 1:
                //resetTargetReport();//reset the report sent to the other station to -100
				//return new Ft8Message(1, 0, toCallsign.callsign, slotSettings.myCallsign
				return new Ft8Message(1, 0, toCallsignStr, slotSettings.myCallsign
                        , slotSettings.grid4());
            case 2:
                return new Ft8Message(1, 0, toCallsignStr, slotSettings.myCallsign, toCallsign.getSnr());
            case 3:
                return new Ft8Message(1, 0, toCallsignStr, slotSettings.myCallsign, "R" + toCallsign.getSnr());
            //transmit mode 4, BG7YOY BG7YOZ RRR
            case 4:
                //return new Ft8Message(1, 0, toCallsign.callsign
				return new Ft8Message(1, 0, toCallsignStr
                        , slotSettings.myCallsign, "RR73");
            //transmit mode 5, BG7YOY BG7YOZ 73
            case 5:
                //return new Ft8Message(1, 0, toCallsign.callsign
				return new Ft8Message(1, 0, toCallsignStr
                        , slotSettings.myCallsign, "73");
						
            //transmit mode 6, CQ BG7YOZ OL50
            case 6:
                //resetTargetReport();//reset sent and received signal reports to -100
                Ft8Message msg = new Ft8Message(1, 0, "CQ", slotSettings.myCallsign
                        , slotSettings.grid4());
                msg.modifier = slotSettings.toModifier;

                return msg;
        }

        return new Ft8Message("CQ", slotSettings.myCallsign
                , slotSettings.grid4());
    }

    /**
     * Build the message sequence
     */
    private void generateFun() {
        functionList.clear();
		
		if (functionOrder == 6){ //if the current sequence is 6 (CQ), build only one message
			functionList.add(new FunctionOfTransmit(6, getFunctionCommand(6), false));
		}
		else{
			for (int i = 1; i <= 6; i++) {
				functionList.add(new FunctionOfTransmit(i, getFunctionCommand(i), false));
			}
		}
		
		for (int i = 0; i < functionList.size(); i++) {
            functionList.get(i).setCurrentOrder(functionOrder);
        }
		
        mutableFunctionsWriter.postValue(functionList);
        //setCurrentFunctionOrder(functionOrder);//set the current message
    }

    /**
     * For maximum compatibility, convert 32-bit float to 16-bit int; some sound cards don't support 32-bit float.
     *
     * @param buffer 32-bit float audio
     * @return 16-bit int
     */
    private short[] float2Short(float[] buffer) {
        short[] temp = new short[buffer.length + 8];//8 extra zero samples, for compatibility with the QP-7C RP2040 audio detection
        for (int i = 0; i < buffer.length; i++) {
            float x = buffer[i];
            if (x > 1.0)
                x = 1.0f;
            else if (x < -1.0)
                x = -1.0f;
            temp[i] = (short) (x * 32767.0);
        }
        return temp;
    }

    private void playFT8Signal(Ft8Message msg, int sentOrder, boolean sentFreeText, long revision,
                               float localTxTone, Settings slotSettings,
                               radio.yl3ask.ft8yl.radio.RadioController.Plan localPlan) {

		
		final int thisPlayback = playbackId.incrementAndGet();
		if (audioTrack != null) {
			LogExt.e(TAG, "⚠ Previous AudioTrack not cleared, forcing release");
			audioTrack.release();
			audioTrack = null;
		}
		
		
		boolean isFT4 = msg.transmitState.isFT4;
		
		if(isFT4)
			LogExt.d(TAG, "--------------playFT4Signal-----------");
		else
			LogExt.d(TAG, "--------------playFT8Signal-----------");
		
        if (slotSettings.connectMode == ConnectMode.DIGIBRIG) {
            try {
                if (onDoTransmitted == null) throw new java.io.IOException("Digibrig connection unavailable");
                long receiveDial = msg.band;
                float audioOffset = msg.freq_hz;
                radio.yl3ask.ft8yl.radio.RadioController.Plan plan =
                        onDoTransmitted.onPrepareDigibrigTransmit(receiveDial, Math.round(audioOffset));
                long txDial = plan.txDialHz;
                float txTone = plan.audioHz + (audioOffset - Math.round(audioOffset));
                if (txTone < 200 || txTone > 3000)
                    throw new java.io.IOException("Split offset puts the FT8 tone outside 200–3000 Hz");
                float[] samples = preparedWaveforms.get(waveformKey(msg, audioOffset, isFT4), txTone);
                if (samples == null) {
                    Log.i(TAG, "Skipped Digibrig TX slot while preparing the current waveform");
                    return;
                }
                if (!msg.transmitState.isCurrent() || !activated || !isTransmitting || Thread.currentThread().isInterrupted())
                    throw new java.io.IOException("Transmission cancelled");
                // The audio goes on air at the transmit delay into the slot this TX is for; it can
                // start up to 50 ms before that slot's boundary, or a little after it.
                long slotMs = isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
                long utc = UtcTimer.getSystemTime();
                long onAir = android.os.SystemClock.elapsedRealtime()
                        + Math.round((double) utc / slotMs) * slotMs + slotSettings.transmitDelay - utc;
                // Progress starts after acknowledged PTT and the first successful audio send.
                onDoTransmitted.onTransmitDigibrig(samples, slotSettings, plan,
                        new java.util.function.IntConsumer() {
                            private boolean published;
                            @Override public void accept(int percent) {
                                if (!msg.transmitState.isCurrent()) return;
                                transmitPercent = percent;
                                if (published) return;
                                published = true;
                                radio.yl3ask.ft8yl.spectrum.TxSpectrogram.publish(samples, 48000, txTone, isFT4,
                                        txDial - plan.state.rxHz, usesSplit(plan), onAir);
                            }
                        });
                if (!msg.transmitState.isCurrent()) return;
                onDoTransmitted.onBeforeTransmit(msg, sentOrder);
                sentSuccessfully(msg, sentOrder, sentFreeText, revision, slotSettings, thisPlayback,
                        Math.round(txDial + (double) txTone));
            } catch (java.io.IOException | RuntimeException error) {
                if (error instanceof DigibrigConnector.OffsetChangedException && error.getSuppressed().length == 0) {
                    Log.i(TAG, "Skipped Digibrig TX slot after the audio offset changed");
                } else if (error instanceof DigibrigConnector.SlotMissedException && error.getSuppressed().length == 0) {
                    Log.i(TAG, "Skipped Digibrig TX slot: too late to key");
                } else if (Thread.currentThread().isInterrupted()) {
                    Log.i(TAG, "Digibrig transmission cancelled");
                } else {
                    Log.e(TAG, "Digibrig transmission failed", error);
                    ToastMessage.show("Digibrig TX failed: " + error.getMessage());
                    setActivated(false);
                }
            } finally {
                finishDigibrigTransmission();
            }
            return;
        }

        if (slotSettings.connectMode == ConnectMode.NETWORK) {//network mode does not play audio
            Log.d(TAG, "playFT8Signal: network TX, waiting for audio to send.");


            AudioDelivery delivery = new AudioDelivery();
            if (onDoTransmitted != null) onDoTransmitted.onTransmitByWifi(msg, delivery);
            long start = android.os.SystemClock.elapsedRealtime();
            int duration = isFT4 ? 5500 : 13100;
            try {
                while (msg.transmitState.isCurrent() && isTransmitting && android.os.SystemClock.elapsedRealtime() - start < duration)
                    Thread.sleep(1);
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            }
            boolean sent = isTransmitting && !Thread.currentThread().isInterrupted() && delivery.complete();
            delivery.cancel(); // No pending packet may escape this playback window.
            afterPlayAudio();
            if (sent) sentSuccessfully(msg, sentOrder, sentFreeText, revision, slotSettings, thisPlayback, null);
            else GeneralVariables.log(TAG, "Review unconfirmed network transmission: " + msg.getMessageText());
            return;
        }

        float[] buffer;
        //buffer = GenerateFT8.generateFt8(msg, GeneralVariables.getBaseFrequency()

		int sampleRate = slotSettings.audioSampleRate;
		
		LogExt.d(TAG, " TX frequency="+ currentTxFrequency ); 
		
		buffer = Ft8DecodedMessage.generateFt8(
            msg,
            //GeneralVariables.getBaseFrequency(),
			localTxTone,
            sampleRate,
            isFT4
            //GeneralVariables.volumePercent // if your JNI supports a volume parameter
		);
		
				
        if (buffer == null) {
			ToastMessage.show("TX failed: could not generate the FT8 audio signal");
			LogExt.e(TAG, "playFT8Signal: generateFt8 returned null");
			GeneralVariables.log(TAG, "TX failed: could not generate the FT8 audio signal (buffer=null)");
            afterPlayAudio();
            return;
        }

		int durationMs = isFT4 ? 4500 : 12500; // rough length, used to size the buffer
		int bufferSize = sampleRate * durationMs / 1000 * 2;
		
		LogExt.d(TAG, String.format("Playing FT%s signal: %.0fHz, about %.1fs long",
            isFT4 ? 4 : 8,
            //GeneralVariables.getBaseFrequency(),
			currentTxFrequency,
            durationMs / 1000.0));

        Log.d(TAG, String.format("playFT8Signal: preparing sound card playback....format: %s, sample rate: %d"
                , slotSettings.audioOutput32Bit ? "Float32" : "Int16"
                , slotSettings.audioSampleRate));

        // BT audio mode: use VOICE_COMMUNICATION to route to the BT SCO device
        // non-BT mode: use MEDIA to route to the speaker (original behavior)
        if (GeneralVariables.btListen) {
            attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
        } else {
            attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
        }

        //myFormat = new AudioFormat.Builder().setSampleRate(FT8Common.SAMPLE_RATE)
        myFormat = new AudioFormat.Builder().setSampleRate(slotSettings.audioSampleRate)
                .setEncoding(slotSettings.audioOutput32Bit ? //float vs int
                        AudioFormat.ENCODING_PCM_FLOAT : AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        int mySession = 0;

        audioTrack = new AudioTrack(attributes, myFormat
                , slotSettings.audioOutput32Bit ? slotSettings.audioSampleRate * 15 * 4
                : slotSettings.audioSampleRate * 15 * 2//float vs int
                , AudioTrack.MODE_STATIC
                , mySession);

		if (audioTrack == null) {
			ToastMessage.show("TX failed: could not initialize audio playback");
			Log.e(TAG, "AudioTrack initialization failed, cannot play audio");
			GeneralVariables.log(TAG, "TX failed: AudioTrack initialization failed, cannot play audio");
			afterPlayAudio();
			return;
		}

		// try to route audio output to a USB device (including the USB_ACCESSORY type common on tablets)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			try {
				AudioManager audioManager =
					(AudioManager) radio.yl3ask.ft8yl.AppContext.getContext()
						.getSystemService(Context.AUDIO_SERVICE);
				if (audioManager != null) {
					StringBuilder deviceLog = new StringBuilder("Audio out:");
					boolean routed = false;
					for (AudioDeviceInfo device :
							audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
						deviceLog.append(" [t=").append(device.getType())
								.append(" ").append(device.getProductName()).append("]");
						if (!routed && (device.getType() == AudioDeviceInfo.TYPE_USB_DEVICE
								|| device.getType() == AudioDeviceInfo.TYPE_USB_HEADSET
								|| device.getType() == AudioDeviceInfo.TYPE_USB_ACCESSORY)) {
							boolean ok = audioTrack.setPreferredDevice(device);
							deviceLog.append("→USB route=").append(ok);
							routed = true;
						}
					}
					GeneralVariables.log(TAG, deviceLog.toString());
				}
			} catch (Exception e) {
				Log.e(TAG, "⚠️ Failed to set USB audio output device: " + e.getMessage());
			}
		}

        //distinguish 32-bit float and int
        int writeResult;
        if (slotSettings.audioOutput32Bit) {
            writeResult = audioTrack.write(buffer, 0, buffer.length
                    , AudioTrack.WRITE_NON_BLOCKING);
        } else {
            short[] audio_data = float2Short(buffer);
            writeResult = audioTrack.write(audio_data, 0, audio_data.length
                    , AudioTrack.WRITE_NON_BLOCKING);
        }

        if (buffer.length == 0 || writeResult != buffer.length) {
            ToastMessage.show("TX failed: incomplete audio write");
            Log.e(TAG, "AudioTrack wrote " + writeResult + " of " + buffer.length + " samples");
            afterPlayAudio();
            return;
        }
        final int playbackSamples = writeResult;
        audioTrack.setPositionNotificationPeriod(Math.max(1, sampleRate / 4));
        // A short write never reaches buffer.length; mark the end of what was actually queued.
        audioTrack.setNotificationMarkerPosition(Math.max(1, playbackSamples));
        audioTrack.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
            @Override
            public void onMarkerReached(AudioTrack audioTrack) {
                if (FT8TransmitSignal.this.audioTrack != audioTrack || playbackId.get() != thisPlayback
                        || !isTransmitting) return;
                afterPlayAudio();
                sentSuccessfully(msg, sentOrder, sentFreeText, revision, slotSettings, thisPlayback,
                        localPlan == null ? null : Math.round(localPlan.rfHz));
            }

            @Override
            public void onPeriodicNotification(AudioTrack track) {
                if (msg.transmitState.isCurrent() && FT8TransmitSignal.this.audioTrack == track
                        && isTransmitting && playbackSamples > 0)
                    transmitPercent = (int) Math.min(100L, 100L * track.getPlaybackHeadPosition() / playbackSamples);
            }
        });
        if (!msg.transmitState.isCurrent() || !isTransmitting) {
            // Stop was pressed while the audio was being prepared; in VOX mode play() alone would transmit.
            afterPlayAudio();
            return;
        }
        if (audioTrack != null && audioTrack.getState() == AudioTrack.STATE_INITIALIZED) {
            try {
				audioTrack.play();
				radio.yl3ask.ft8yl.spectrum.TxSpectrogram.publish(buffer, sampleRate, localTxTone, isFT4,
						localPlan == null ? 0 : localPlan.txDialHz - localPlan.state.rxHz, usesSplit(localPlan),
						android.os.SystemClock.elapsedRealtime());
				audioTrack.setVolume(volume);
				// The marker is the only unkey; if the device vanishes mid-playback it never fires.
				final AudioTrack playing = audioTrack;
				mainHandler.postDelayed(() -> {
					if (playbackId.get() == thisPlayback && audioTrack == playing) {
						Log.w(TAG, "Playback end was not reported; releasing PTT");
						afterPlayAudio();
					}
				}, 1000L * playbackSamples / sampleRate + 2000);
			} catch (IllegalStateException e) {
				LogExt.e(TAG, "❌ play() threw IllegalStateException: " + e.getMessage());
				afterPlayAudio(); // force cleanup
				return;
			}
        }
		else {
			LogExt.d(TAG, "❌ AudioTrack not initialized, cannot play!");
			afterPlayAudio();
			return;
		}
		
    }

    private static QsoExchange newExchange() {
        RadioState state = RadioState.current();
        return new QsoExchange(state.band, state.isFT4);
    }

    private boolean matchesExchange(Ft8Message msg) {
        RadioState state = RadioState.current();
        return exchange.band == state.band && exchange.ft4 == state.isFT4
                && msg.band == exchange.band && (msg.signalFormat == FT8Common.FT4_MODE) == exchange.ft4;
    }

    /** All links report only a completed attempt. Stop, reselection and later playback invalidate it. */
    private void sentSuccessfully(Ft8Message msg, int order, boolean free, long revision, Settings slotSettings, int playback, Long rf) {
        Runnable completed = null;
        synchronized (qsoLock) {
            if (!msg.transmitState.isCurrent() || free || revision != selection || playback != playbackId.get() || toCallsign == null
                    || !msg.getCallsignTo().equals(toCallsign.callsign) || order != functionOrder
                    || !matchesExchange(msg)) return;
            lastTransmitFrequency = rf;
            if (exchange.sent(msg.extraInfo)) completed = completeLocked(slotSettings);
        }
        if (completed != null) completed.run();
        if (order == 5) finishFinal73(order, msg.getCallsignTo(), free, msg, revision);
    }

    private static int slotDuration(boolean ft4) {
        return ft4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
    }

    private boolean eligibleRetry(FinalMessageCompletion.Reply reply, int limit) {
        RadioState state = RadioState.current();
        return reply != null && activated && !transmitFreeText && !state.phoneMode
                && reply.eligible(UtcTimer.getSystemTime(), state.band,
                        slotDuration(state.isFT4), sequential, limit);
    }

    private void finishFinal73(int sentOrder, String sentTarget, boolean sentFreeText, Ft8Message sent, long revision) {
        synchronized (qsoLock) {
            if (revision != selection) return;
            String currentTarget = toCallsign == null ? null : toCallsign.callsign;
            if (!FinalMessageCompletion.shouldReturnToCq(sentOrder, sentTarget, sentFreeText,
                    functionOrder, currentTarget)) return;
            int attempts = selectedRetry == null ? 1 : selectedRetry.sent + 1;
            candidates.remove(sentTarget);
            boolean logged = saveQso;
            resetCqLocked();
            if (activated && logged) lastFinal = new FinalMessageCompletion.Reply(sentTarget, sent.band,
                    sent.getSlotStartUtc(), slotDuration(sent.signalFormat == FT8Common.FT4_MODE), attempts);
            mutableFunctionOrderWriter.postValue(functionOrder);
        }
        prestageDigibrig();
    }

    // A repeat is a courtesy reply for an already logged QSO. It never enters the caller queue.
    private boolean retryFinal73(ArrayList<Ft8Message> messages, Settings slotSettings) {
        FinalMessageCompletion.Reply previous = lastFinal;
        if (previous == null || !eligibleRetry(previous, slotSettings.noReplyLimit) || functionOrder != 6
                || toCallsign == null || !"CQ".equals(toCallsign.callsign)) return false;
        for (Ft8Message m : messages) {
            if (!previous.matches(m.getCallsignFrom(), GeneralVariables.checkIsMyCallsign(m.getCallsignTo(), slotSettings.myCallsign),
                    m.extraInfo == null ? null : m.extraInfo.trim(), m.band, m.getSlotStartUtc(),
                    slotDuration(m.signalFormat == FT8Common.FT4_MODE))) continue;
            if (lastFinal != previous || forceOnce || !eligibleRetry(previous, slotSettings.noReplyLimit)
                    || GeneralVariables.checkIsExcludeCallsign(previous.station)
                    || GeneralVariables.isHiddenCallsign(previous.station)) return false;
            selectLocked(new TransmitCallsign(0, 0, previous.station, m.freq_hz, m.getSequence(), m.snr),
                    5, "");
            saveQso = true;
            selectedRetry = previous;
            LogExt.d(TAG, "Repeated RR73 from " + previous.station + ", 73 attempt " + (previous.sent + 1));
            return true;
        }
        return false;
    }

    private void finishDigibrigTransmission() {
        radio.yl3ask.ft8yl.spectrum.TxSpectrogram.clear();
        isTransmitting = false;
        mutableIsTransmittingWriter.postValue(false);
    }

    private void afterPlayAudio() {
        radio.yl3ask.ft8yl.spectrum.TxSpectrogram.clear();
        if (onDoTransmitted != null) {
            onDoTransmitted.onAfterTransmit(getFunctionCommand(functionOrder), functionOrder);
        }
        isTransmitting = false;
        mutableIsTransmittingWriter.postValue(false);
        if (audioTrack != null) {
            audioTrack.release();
            audioTrack = null;
        }
    }

    /** Claim once while the original contact still owns the reports. Persist outside the lock. */
    private Runnable completeLocked(Settings snapshot) {
        if (saveQso || toCallsign == null || !exchange.exchanged()) return null;
        candidates.remove(toCallsign.callsign);
        saveQso = true;
        if (messageStartTime == 0) messageStartTime = UtcTimer.getSystemTime();
        String station = toCallsign.callsign;
        String me = snapshot.myCallsign;
        String grid = snapshot.grid4();
        String mode = exchange.ft4 ? "FT4" : "FT8";
        long start = messageStartTime, end = UtcTimer.getSystemTime(), band = exchange.band;
        int tx = exchange.sentReport();
        int rx = exchange.receivedReport();
        int tone = Math.round(currentTxFrequency);
        Long rf = lastTransmitFrequency;
        return () -> {
            GeneralVariables.qsoCnt++;
            databaseOpr.writeConfig("qsoCnt", String.valueOf(GeneralVariables.qsoCnt), null);
            String otherGrid = GeneralVariables.getGridByCallsign(station, databaseOpr);
            if (onTransmitSuccess != null) {
                onTransmitSuccess.doAfterTransmit(new QSLRecord(start, end, me, grid, station, otherGrid,
                        tx, rx, mode, band, tone).withTransmitRfHz(rf));
                GeneralVariables.addQSLCallsign(station);
                ToastMessage.show(String.format("[QSO] : %s , at %s", station,
                        BaseRigOperation.getFrequencyAllInfo(band)));
            }
        };
    }

    public void selectMessage(int order) {
        synchronized (qsoLock) {
            selection++;
            forceOnce = true;
            noReplyCount = 0;
            setOrderLocked(order);
        }
        prestageDigibrig();
    }

    private void setOrderLocked(int order) {
        lastFinal = selectedRetry = null;
        functionOrder = order;
        for (FunctionOfTransmit function : functionList) function.setCurrentOrder(order);
        mutableFunctionsWriter.postValue(functionList);
    }

    /**
     * Find the number of the other station's reply in this message list; -1 if none
     *
     * @param messages message list
     * @return message number
     */
    private int checkFunctionOrdFromMessages(ArrayList<Ft8Message> messages, String me) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            Ft8Message msg = messages.get(i);
            if (!matchesExchange(msg)) continue;
            if (SignalReportSelection.observeReply(toCallsign, msg.getCallsignFrom(),
                    GeneralVariables.checkIsMyCallsign(msg.getCallsignTo(), me),
                    msg.getSequence(), sequential, msg.snr)) {
                exchange.heard(msg.extraInfo);
                return GeneralVariables.checkFunOrder(msg);
            }
        }
        return -1;
    }

	private final Map<String, CqDirected.Place> places = new java.util.HashMap<>();

	/** Where a callsign or prefix is, from the callsign database; cached, null if unknown. */
	private synchronized CqDirected.Place placeOf(String callsign) {
		if (callsign == null || GeneralVariables.callsignDatabase == null) return null;
		String key = callsign.replace("<", "").replace(">", "").trim().toUpperCase(java.util.Locale.ROOT);
		if (key.isEmpty() || key.contains("...")) return null;
		if (places.containsKey(key)) return places.get(key);
		radio.yl3ask.ft8yl.callsign.CallsignInfo info = GeneralVariables.callsignDatabase.getCallInfo(key);
		CqDirected.Place place = info == null ? null : new CqDirected.Place(info.Continent, info.ITUZone, info.DXCC);
		if (places.size() > 1_000) places.clear();
		places.put(key, place);
		return place;
	}

    public void parseMessages(ArrayList<Ft8Message> input) {
        parseMessages(input, preferences());
    }

    public void parseMessages(ArrayList<Ft8Message> input, Settings slotSettings) {
        parseMessages(input, slotSettings, RadioState.current());
    }

    public void parseMessages(ArrayList<Ft8Message> input, Settings slotSettings, RadioState state) {
        if (!session.sameSession(state) || !state.isCurrent() || state.phoneMode) return;
        String me = slotSettings.myCallsign;
        if (me == null || me.length() < 3) return;
        long revision;
        int slot;
        synchronized (qsoLock) {
            revision = selection;
            slot = sequential;
        }

        ArrayList<Ft8Message> messages = new ArrayList<>(input);
        boolean receiving = !messages.isEmpty() && messages.get(0).getSequence() != slot;
        // Grid and prefix lookups can block. Missing entries are directed CQs for someone else.
        Map<Ft8Message, String> grids = new java.util.IdentityHashMap<>();
        if (receiving) {
            for (Ft8Message msg : messages) {
                if (msg.checkIsCQ() && !CqDirected.mayAnswer(msg.callsignTo,
                        placeOf(me), placeOf(msg.getCallsignFrom()), this::placeOf)) continue;
                grids.put(msg, msg.getMaidenheadGrid(databaseOpr));
            }
        }

        List<String> waiting, ignored;
        Runnable completed;
        synchronized (qsoLock) {
            if (!state.isCurrent() || revision != selection || slot != sequential) return;
            long now = UtcTimer.getSystemTime();
            candidates.dropExpired(now);
            for (Ft8Message msg : messages) {
                String to = msg.getCallsignTo();
                candidates.dropMovedOn(msg.getCallsignFrom(), to,
                        to != null && GeneralVariables.checkIsMyCallsign(to, me));
            }
            if (!receiving) return;
            int reply = checkFunctionOrdFromMessages(messages, me);
            Ft8Message best = chooseLocked(messages, grids, slotSettings, now);
            completed = advanceLocked(messages, reply, best, slotSettings);
            waiting = candidates.messages();
            ignored = new ArrayList<>(failed);
        }
        if (completed != null) completed.run();
        prestageDigibrig();
        GeneralVariables.SendtoSSE_field("callmelist", "");
        for (String text : waiting) GeneralVariables.SendtoSSE_field("callmelist", text);
        GeneralVariables.SendtoSSE_field("ignorelist", "");
        for (String station : ignored) GeneralVariables.SendtoSSE_field("ignorelist", station);
        GeneralVariables.SendtoSSE_field("cqcnt", String.valueOf(noReplyCount()));
        GeneralVariables.SendtoSSE_field("maxretry", String.valueOf(slotSettings.noReplyLimit));
    }

    private Ft8Message chooseLocked(List<Ft8Message> messages, Map<Ft8Message, String> grids,
                                    Settings slotSettings, long now) {
        String me = slotSettings.myCallsign;
        String myGrid = slotSettings.grid4();
        sequencer.setScoreWeight(slotSettings.autoFollowCQOrder);
        String target = toCallsign == null ? null : toCallsign.callsign;
        for (int pass = 0; pass <= 10; pass++) {
            Ft8Message best = null;
            double highest = 0;
            for (int i = messages.size() - 1; i >= 0; i--) {
                Ft8Message msg = messages.get(i);
                String from = msg.getCallsignFrom();
                if (followsStation(toCallsign, slotSettings) && from.equals(target) && msg.freq_hz > 0
                        && Math.abs(currentTxFrequency - msg.freq_hz) > 1) {
                    useTxFrequency(msg.freq_hz);
                    toCallsign.frequency = msg.freq_hz;
                }
                if (!grids.containsKey(msg) || QsoSequencer.ignores(msg, target, failed.contains(from), slotSettings)) continue;
                int order = QsoSequencer.heardOrder(msg);
                if (QsoSequencer.callsMe(msg, me)) {
                    candidates.offer(new CandidateQueue.Caller(from, order, msg.freq_hz, msg.getSequence(),
                            msg.snr, msg.extraInfo, msg.getMessageText(), now));
                    failed.remove(from);
                }
                if (order == 4 && "RR73".equalsIgnoreCase(msg.extraInfo.trim())
                        && GeneralVariables.checkIsMyCallsign(msg.getCallsignTo(), me)) continue;
                double score = sequencer.score(msg, order, msg.snr, grids.get(msg), myGrid, me);
                if (slotSettings.autoFollowCQ && score > highest) {
                    highest = score;
                    best = msg;
                }
            }
            if (best != null || failed.isEmpty() || !slotSettings.autoFollowCQ) return best;
            failed.remove(0);
        }
        return null;
    }

    private Runnable advanceLocked(ArrayList<Ft8Message> messages, int reply, Ft8Message best, Settings slotSettings) {
        if (forceOnce) {
            forceOnce = false;
            return null;
        }
        if (selectedRetry != null) {
            if (eligibleRetry(selectedRetry, slotSettings.noReplyLimit)) return null;
            resetCqLocked();
        }
        if (retryFinal73(messages, slotSettings)) return null;
        lastFinal = null;
        if (toCallsign == null) {
            resetCqLocked();
            return null;
        }
        if (reply == -1 && !isCQ(toCallsign.callsign)) noReplyCount++;
        if (reply == -1 && QsoSequencer.givesUp(noReplyCount, slotSettings.noReplyLimit)) {
            String station = toCallsign.callsign;
            if (!failed.contains(station)) failed.add(station);
            candidates.remove(station);
            resetCqLocked();
            if (best == null && candidates.size() == 0) return null;
        }

        Runnable completed = null;
        QsoSequencer.Step step;
        int bestOrder = best == null ? 0 : QsoSequencer.orderWithUs(best, QsoSequencer.heardOrder(best), slotSettings.myCallsign);
        if (isCQ(toCallsign.callsign)) {
            step = QsoSequencer.whileCallingCq(best != null, bestOrder, candidates.size() == 0);
        } else if (reply != -1) {
            functionOrder = reply + 1;
            if (QsoSequencer.logsQso(reply, saveQso)) completed = completeLocked(slotSettings);
            step = QsoSequencer.afterReply(reply, candidates.size() == 0);
        } else {
            step = QsoSequencer.withoutReply(functionOrder, candidates.size() == 0);
        }
        switch (step) {
            case CALL_QUEUED:
                CandidateQueue.Caller caller = candidates.poll();
                selectLocked(new TransmitCallsign(0, 0, caller.station, caller.frequency,
                        caller.sequence, caller.snr), caller.order + 1, caller.extraInfo);
                exchange.heard(caller.extraInfo);
                break;
            case CALL_BEST:
                selectLocked(new TransmitCallsign(0, 0, best.getCallsignFrom(), best.freq_hz,
                        best.getSequence(), best.snr), QsoSequencer.callOrder(bestOrder), best.extraInfo);
                if (bestOrder > 0) exchange.heard(best.extraInfo);
                break;
            case ADVANCE:
                noReplyCount = 0;
                setOrderLocked(functionOrder);
                mutableFunctionOrderWriter.postValue(functionOrder);
                break;
            case KEEP_CALLING:
                generateFun();
                mutableToCallsignWriter.postValue(toCallsign);
                mutableFunctionOrderWriter.postValue(functionOrder);
                break;
            case RETURN_TO_CQ:
                resetCqLocked();
                break;
        }
        return completed;
    }

    public boolean isSynFrequency() {
        return preferences().synFrequency;
    }


    public boolean isActivated() {
        return activated;
    }

    public void setActivated(boolean activated) {
        if (activated && RadioState.current().phoneMode) return;
        if (activated && !this.activated) GeneralVariables.resetLaunchSupervision();
        synchronized (qsoLock) {
            if (this.activated != activated) {
                selection++;
                noReplyCount = 0;
            }
            this.activated = activated;
        }
        if (activated) prestageDigibrig();
        if (!this.activated) {//force transmit off
            setTransmitting(false);
            cancelFinalRetry();
        }
        mutableIsActivatedWriter.postValue(activated);
    }

    public boolean isTransmitting() {
        return isTransmitting;
    }

    public boolean matchesTxAudioOffset(int audioHz) {
        return Math.round(currentTxFrequency) == audioHz;
    }

    /** Include the Digibrig worker until guarded PTT release has completed. */
    public boolean isTransmitAudioActive() {
        synchronized (digibrigTxLock) {
            return isTransmitting || digibrigTxThread != null;
        }
    }

    public Ft8Message getCurrentMessage() {
        return currentMessage;
    }

    public void setTransmitting(boolean transmitting) {
        if (transmitting && RadioState.current().phoneMode) return;
        if (preferences().myCallsign.length() < 3 && transmitting) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.callsign_error));
            return;
        }
        boolean wasTransmitting;
        synchronized (digibrigTxLock) {
            wasTransmitting = isTransmitting;
            isTransmitting = transmitting;
            if (!transmitting && digibrigTxThread != null && digibrigTxThread != Thread.currentThread()) {
                digibrigTxThread.interrupt();
                cancelledTxThread = digibrigTxThread;
            }
        }
        if (!transmitting) {
            playbackId.incrementAndGet();
            AudioTrack track = audioTrack; // the TX thread may release and clear it concurrently
            boolean hadAudio = track != null;
            if (hadAudio) {
                try { if (track.getState() != AudioTrack.STATE_UNINITIALIZED) track.pause(); }
                catch (IllegalStateException released) { /* already released by the TX thread */ }
            }
            if (onDoTransmitted != null && (hadAudio || (wasTransmitting && preferences().connectMode != ConnectMode.DIGIBRIG)))
                onDoTransmitted.onAfterTransmit(getFunctionCommand(functionOrder), functionOrder);
        }
        mutableIsTransmittingWriter.postValue(transmitting);
    }

    /** Publish the transmit slot again at each receive capture, for views that show it. */
    public void announceSlot() {
        mutableSequentialWriter.postValue(sequential);
    }

    public void restTransmittingAndChangeSeq() {
        if (preferences().myCallsign.length() >= 3) selectSlot((UtcTimer.getNowSequential() + 1) % 2);
    }

    private void resetTargetReport() {
        lastFinal = selectedRetry = null;
        exchange = newExchange();
        lastTransmitFrequency = null;
        saveQso = false;
    }

    public void selectSlot(int slot) {
        synchronized (qsoLock) {
            sequential = slot & 1;
            resetCqLocked();
        }
        prestageDigibrig();
    }

    public void resetToCQ() {
        synchronized (qsoLock) { resetCqLocked(); }
        prestageDigibrig();
    }

    public void selectCQ() {
        synchronized (qsoLock) {
            resetCqLocked();
            forceOnce = true;
        }
        prestageDigibrig();
    }

    private void resetCqLocked() {
        String me = preferences().myCallsign;
        int i3 = me == null || me.length() < 3 ? 1 : GenerateFT8.checkI3ByCallsign(me);
        selectLocked(new TransmitCallsign(i3, 0, "CQ", sequential), 6, "");
    }

    public void callToCallSign(String station, int otherSlot, boolean next, int snr, float frequency) {
        if (preferences().myCallsign.length() < 3) {
            ToastMessage.show("My callsign is empty");
            return;
        }
        synchronized (qsoLock) {
            if (next) sequential = (otherSlot + 1) % 2;
            callLocked(station, snr, frequency);
        }
        prestageDigibrig();
    }

    public void selectStation(String station) {
        if (preferences().myCallsign.length() < 3) {
            ToastMessage.show("My callsign is empty");
            return;
        }
        synchronized (qsoLock) {
            callLocked(station, -31, GeneralVariables.getBaseFrequency());
            forceOnce = true;
        }
        prestageDigibrig();
    }

    public void resumeCalling() {
        if (preferences().myCallsign.length() < 3) return;
        synchronized (qsoLock) {
            if (toCallsign == null || isCQ(toCallsign.callsign)) return;
            boolean forced = forceOnce;
            callLocked(toCallsign.callsign, toCallsign.snr, GeneralVariables.getBaseFrequency());
            forceOnce = forced;
        }
        prestageDigibrig();
    }

    private void callLocked(String station, int snr, float frequency) {
        int i3 = GenerateFT8.checkI3ByCallsign(preferences().myCallsign);
        float tone = preferences().synFrequency && frequency > 0 ? frequency : GeneralVariables.getBaseFrequency();
        selectLocked(new TransmitCallsign(i3, 0, station, tone, sequential, snr), 1, "");
    }

    public boolean isCallingCQ() {
        synchronized (qsoLock) { return toCallsign == null || isCQ(toCallsign.callsign); }
    }

    public boolean isTransmitFreeText() {
        return transmitFreeText;
    }

    public void setFreeText(String freeText) {
        this.freeText = freeText;
        prestageDigibrig();
    }

    private void cancelFinalRetry() {
        synchronized (qsoLock) {
            lastFinal = null;
            if (selectedRetry != null) resetCqLocked();
        }
    }

    public void setTransmitFreeText(boolean transmitFreeText) {
        if (transmitFreeText) cancelFinalRetry();
        
		this.transmitFreeText = transmitFreeText;
        prestageDigibrig();
        if (transmitFreeText) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.trans_free_text_mode));
        } else {
            ToastMessage.show((GeneralVariables.getStringFromResource(R.string.trans_standard_messge_mode)));
        }
    }


	private class DoTransmitRunnable implements Runnable {	
        FT8TransmitSignal transmitSignal;

        private final RadioState state;

        DoTransmitRunnable(FT8TransmitSignal transmitSignal, RadioState state) {
            this.state = state;
            this.transmitSignal = transmitSignal;
        }

        @SuppressLint("DefaultLocale")
        @Override
        public void run() {
            Settings slotSettings = preferences();
            Ft8Message msg;
            int order, attempt;
            boolean free;
            long revision;
            synchronized (qsoLock) {
                if (!state.isCurrent()) return;
                revision = selection;
                order = functionOrder;
                free = transmitFreeText;
                attempt = selectedRetry == null ? noReplyCount + 1 : selectedRetry.sent + 1;
                if (order == 1 || order == 2 || messageStartTime == 0) messageStartTime = UtcTimer.getSystemTime();
                if (free) {
                    msg = new Ft8Message("CQ", slotSettings.myCallsign, freeText);
                    msg.i3 = msg.n3 = 0;
                } else {
                    msg = getFunctionCommand(order, slotSettings);
                }
                msg.modifier = slotSettings.toModifier;
                msg.freq_hz = currentTxFrequency;
                msg.band = state.band;
                msg.signalFormat = state.isFT4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE;
                msg.transmitState = state;
                currentMessage = msg;
            }

            synchronized (digibrigTxLock) {
                // Picking a new station mid-slot cancels the current worker; give it a moment to
                // unkey instead of dropping this transmission. A worker still running normally wins.
                long giveUp = android.os.SystemClock.elapsedRealtime() + 1000;
                boolean waited = false;
                while (digibrigTxThread != null && digibrigTxThread == cancelledTxThread
                        && android.os.SystemClock.elapsedRealtime() < giveUp) {
                    waited = true;
                    try { digibrigTxLock.wait(giveUp - android.os.SystemClock.elapsedRealtime()); }
                    catch (InterruptedException e) { return; }
                }
                if (!state.isCurrent() || !activated || digibrigTxThread != null) return;
                // The wait can carry a mid-slot start past the point where the audio still fits.
                if (waited) {
                    boolean ft4 = state.isFT4;
                    long now = UtcTimer.getSystemTime();
                    if (UtcTimer.sequential(now, ft4) != sequential || now % slotMs(ft4) >= latestStartMs(ft4)) return;
                }
                digibrigTxThread = Thread.currentThread();
            }
            try {
            float localTxTone = msg.freq_hz;
            radio.yl3ask.ft8yl.radio.RadioController.Plan localPlan = null;
            if (slotSettings.connectMode != ConnectMode.DIGIBRIG && transmitSignal.onDoTransmitted != null) {
                try {
                    localPlan = transmitSignal.onDoTransmitted.onPrepareLocalTransmit(msg.band, localTxTone);
                    if (localPlan != null) localTxTone = localPlan.audioHz;
                    if (!state.isCurrent() || !activated || Thread.currentThread().isInterrupted()) return;
                    transmitSignal.onDoTransmitted.onBeforeTransmit(msg, order);
                } catch (KeySkipped skipped) {
                    Log.i(TAG, "Skipped local TX: " + skipped.getMessage());
                    try { transmitSignal.onDoTransmitted.onAfterTransmit(msg, order); }
                    catch (RuntimeException releaseError) { Log.w(TAG, "Release after a skipped key failed", releaseError); }
                    return;
                } catch (java.io.IOException | RuntimeException error) {
                    Log.e(TAG, "Could not key the radio", error);
                    try { transmitSignal.onDoTransmitted.onAfterTransmit(msg, order); }
                    catch (RuntimeException releaseError) { error.addSuppressed(releaseError); }
                    transmitSignal.setActivated(false);
                    ToastMessage.show("Could not key the radio: " + error.getMessage());
                    return;
                }
            }
			//ToastMessage.show(String.format("Send %s",order)); BV6LC

            boolean cancelled;
            synchronized (digibrigTxLock) {
                cancelled = !state.isCurrent() || !activated;
                if (!cancelled) {
                    transmitPercent = -1;
                    transmitSignal.isTransmitting = true;
                }
            }
            if (cancelled) {
                if (slotSettings.connectMode != ConnectMode.DIGIBRIG && onDoTransmitted != null)
                    onDoTransmitted.onAfterTransmit(msg, order);
                return;
            }
            transmitSignal.mutableIsTransmittingWriter.postValue(true);


			// show the transmit message
			//if(GeneralVariables.Power>0)
			//	transmitSignal.mutableTransmittingMessageWriter.postValue(String.format(" (%.0fHz) %s (%.1fw)"
			//			, GeneralVariables.getBaseFrequency()
			//else				
				transmitSignal.mutableTransmittingMessageWriter.postValue(String.format(" (%.0fHz) %s"
						//, GeneralVariables.getBaseFrequency()
						, currentTxFrequency
						, msg.getMessageText()));
					
					
			LogExt.d(TAG ,  " TX start Ord:"+order+String.format(" TX:(%.0fHz) %s Cnt=%d/%d"
                    //, GeneralVariables.getBaseFrequency()
					, currentTxFrequency
                    , msg.getMessageText() ,attempt, slotSettings.noReplyLimit) );
			
			//mutableSequentialWriter.postValue(toCallsign.sequential^1);//notify the transmit sequence changed
			
			GeneralVariables.SendtoSSE_field("cq",msg.getMessageText());	
			GeneralVariables.SendtoSSE_field("maxretry",String.valueOf(slotSettings.noReplyLimit));

            long delay = 0;
            if (slotSettings.connectMode != ConnectMode.DIGIBRIG)
                delay = Math.max(500, slotSettings.transmitDelay + slotSettings.pttDelay);
				

            //the rig may need some delay, so the timing is not exact
            try {//give the rig 100 ms to respond
                Thread.sleep(delay); //after the PTT command, give the rig time to respond, default 100 ms (set in Config)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (slotSettings.connectMode == ConnectMode.DIGIBRIG) {
                    transmitSignal.finishDigibrigTransmission();
                    return;
                }
            }

            if (!msg.transmitState.isCurrent() || !activated || !isTransmitting || Thread.currentThread().isInterrupted()) {
                if (slotSettings.connectMode != ConnectMode.DIGIBRIG) afterPlayAudio();
                else transmitSignal.finishDigibrigTransmission();
                return;
            }
            try {
                transmitSignal.playFT8Signal(msg, order, free, revision, localTxTone, slotSettings, localPlan);
            } catch (RuntimeException error) {
                if (slotSettings.connectMode != ConnectMode.DIGIBRIG) afterPlayAudio();
                throw error;
            }
            // Playback now owns local PTT release.

            } finally {
                synchronized (digibrigTxLock) {
                    if (digibrigTxThread == Thread.currentThread()) digibrigTxThread = null;
                    if (cancelledTxThread == Thread.currentThread()) cancelledTxThread = null;
                    digibrigTxLock.notifyAll();
                }
                Thread.interrupted();
                prestageDigibrig();
            }
        }
    }
	
	/**
	 * Builds the slot timer for the current mode. The timer fires at each slot boundary from the
	 * live clock, so rotation and clock sync need no rebuild; only an FT8/FT4 switch does, and only
	 * then is the TX slot picked again (sequence numbers mean different slots per mode).
	 */
	/**
	 * Latest slot offset at which a manual start still fits: FT4 audio is 5.04 s of a 7.5 s slot,
	 * and Digibrig refuses to key after 1.9 s and takes a few hundred ms to get there.
	 */
	/** A queued local key found its transmission cancelled or its slot gone: skip it, quietly. */
	public static final class KeySkipped extends RuntimeException {
		public KeySkipped(String why) { super(why); }
	}

	/**
	 * Whether {@code msg} may still be keyed now, checked by the PTT task just before keying:
	 * transmit on, still the message being sent, in its slot and before the latest start.
	 */
	public boolean mayKey(Ft8Message msg) {
        if (msg.transmitState == null || !msg.transmitState.isCurrent()) return false;
		boolean ft4 = msg.transmitState.isFT4;
		long now = UtcTimer.getSystemTime();
		return activated && currentMessage == msg && UtcTimer.sequential(now, ft4) == sequential
				&& now % slotMs(ft4) < latestStartMs(ft4);
	}

	/** Milliseconds until the current slot's latest start; 0 once it has passed. */
	public long msUntilLatestStart() {
		boolean ft4 = RadioState.current().isFT4;
		return Math.max(0, latestStartMs(ft4) - UtcTimer.getSystemTime() % slotMs(ft4));
	}

	// Slot decisions read the mode and the clock once, so one decision never mixes FT4 with FT8
	// or two instants either side of a slot boundary.
	private static long slotMs(boolean ft4) {
		return ft4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
	}

	private static long latestStartMs(boolean ft4) {
		return preferences().connectMode == ConnectMode.DIGIBRIG ? 1500 : ft4 ? 1900 : 2500;
	}

	/** Stops the slot timer and transmit workers for good; call after setActivated(false). */
	public void dispose() {
        GeneralVariables.mutablePower.removeObserver(powerObserver);
		if (transmitSlotTimer != null) {
			transmitSlotTimer.stop();
			transmitSlotTimer = null;
		}
		// shutdown, not shutdownNow: a running worker still owns its PTT release.
		doTransmitThreadPool.shutdown();
	}

	public void restartTimer() {
			boolean ft4 = RadioState.current().isFT4;
			int slotLen = ft4
					? FT8Common.FT4_SLOT_TIME_MILLISECOND
					: FT8Common.FT8_SLOT_TIME_MILLISECOND;
			if (transmitSlotTimer != null && timerSlotLen == slotLen) return;

			if (transmitSlotTimer != null) {
				transmitSlotTimer.stop();
			}
			sequential = (UtcTimer.sequential(UtcTimer.getSystemTime(), ft4) + 1) % 2;
			mutableSequentialWriter.setValue(sequential);
			timerSlotLen = slotLen;

			transmitSlotTimer = new UtcTimer(slotLen, new OnUtcTimer() {
				@Override
				public void doOnSecTimer(long utc) {
					if (GeneralVariables.isLaunchSupervisionTimeout()) {
						setActivated(false);
						return;
					}

					RadioState state = RadioState.current();
					if (state.isFT4 == ft4 && UtcTimer.sequential(utc, ft4) == sequential && activated) {
						if (preferences().myCallsign.length() < 3) {
							ToastMessage.show(GeneralVariables.getStringFromResource(R.string.callsign_error));
							return;
						}
						doTransmit(state);
					}
				}
			});
			transmitSlotTimer.start();
	}

    private static Object waveformKey(Ft8Message m, float tone, boolean ft4) {
        return java.util.Arrays.asList(m.i3, m.n3, m.callsignFrom, m.callsignTo,
                m.modifier, m.extraInfo, m.maidenGrid, m.rtty_state, m.r_flag, m.rtty_tu,
                m.eu_serial, m.arrl_rac, m.arrl_class, m.dx_call_to2, m.report,
                m.callFromHash10, m.callFromHash12, m.callFromHash22,
                m.callToHash10, m.callToHash12, m.callToHash22, tone, ft4, m.transmitState);
    }

    /** Prepare CAT asynchronously before the transmit slot when settings change. */
    public void prestageDigibrig() {
        Settings slotSettings = preferences();
        RadioState state = RadioState.current();
        if (!session.sameSession(state) || state.phoneMode) return;
        long receiveDial = state.band;
        if (!activated || isTransmitAudioActive() || slotSettings.connectMode != ConnectMode.DIGIBRIG
                || onDoTransmitted == null || receiveDial <= 0) return;
        float tone = currentTxFrequency;
        int audioHz = Math.round(tone);
        if (audioHz >= 200 && audioHz <= 3000) {
            Ft8Message message = transmitFreeText
                    ? new Ft8Message("CQ", slotSettings.myCallsign, freeText)
                    : getFunctionCommand(functionOrder, slotSettings);
            if (transmitFreeText) { message.i3 = 0; message.n3 = 0; }
            message.modifier = slotSettings.toModifier;
            boolean ft4 = state.isFT4;
            message.transmitState = state;
            Object key = waveformKey(message, tone, ft4);
            preparedWaveforms.prepare(key, tone, ft4,
                    (frequency, mode) -> Ft8DecodedMessage.generateFt8(message, frequency, 48000, mode));
            if (state.isCurrent()) onDoTransmitted.onPrestageDigibrig(receiveDial, audioHz);
        }
    }

	// depending on the current call state, check whether the audio frequency needs adjusting
	private void updateTxFrequencyForCurrentState() {
		if (toCallsign == null || "CQ".equalsIgnoreCase(toCallsign.callsign)) {
			useTxFrequency(GeneralVariables.getBaseFrequency());
		} else {
			if (followsStation(toCallsign, preferences())) {
				useTxFrequency(toCallsign.frequency);
			} else {
				useTxFrequency(GeneralVariables.getBaseFrequency());
			}
		}

		LogExt.d(TAG, "🎯 updateTxFrequency → " + currentTxFrequency + " Hz");
		
	}
	private static boolean isCQ(String callsign) {
		return callsign == null || callsign.isEmpty() || "CQ".equalsIgnoreCase(callsign);
	}

}
