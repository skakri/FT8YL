package radio.yl3ask.ft8yl.ft8transmit;
/**
 * Transmit-related class, including the automatic QSO sequencing logic.
 * @author BGY70Z
 * @date 2023-03-20
 * @author BV6LC 
 * @date 2025-10-07
 * Automatic QSO handling after transmit and decode
 * @author BV6LC
  */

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
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;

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

	private Ft8Message currentMessage; //current message
	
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

    public MutableLiveData<TransmitCallsign> mutableToCallsign = new MutableLiveData<>();

    private volatile int functionOrder = 6;
    public MutableLiveData<Integer> mutableFunctionOrder = new MutableLiveData<>();//changes of the message order
    private volatile boolean activated = false;//whether transmitting is enabled
    public MutableLiveData<Boolean> mutableIsActivated = new MutableLiveData<>();
    public volatile int sequential;//transmit sequence (slot)
    public MutableLiveData<Integer> mutableSequential = new MutableLiveData<>();
	
	// audio frequency for this transmission (not written back to settings)
	private volatile float currentTxFrequency = -1;
	/** The tone actually used: the base frequency, or the other station's when following it. */
	public final MutableLiveData<Float> mutableTxFrequency = new MutableLiveData<>();

	/** The station being worked when the operator last set the tone; its frequency is not followed. */
	private volatile String toneSetFor;

	private boolean followsStation(TransmitCallsign target) {
		return GeneralVariables.synFrequency && target != null && target.frequency > 0
				&& !java.util.Objects.equals(target.callsign, toneSetFor);
	}

	/** Sent through the radio's split or Fake It's moved dial, rather than plain simplex. */
	private static boolean usesSplit(radio.yl3ask.ft8yl.radio.RadioController.Plan plan) {
		return plan != null && (plan.policy == radio.yl3ask.ft8yl.radio.RadioController.Policy.FAKE_IT
				|| plan.state.split == radio.yl3ask.ft8yl.radio.RadioController.Split.ON);
	}

	private void useTxFrequency(float hz) {
		currentTxFrequency = hz;
		mutableTxFrequency.postValue(hz);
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
    public MutableLiveData<Boolean> mutableIsTransmitting = new MutableLiveData<>();//whether transmitting
    public MutableLiveData<String> mutableTransmittingMessage = new MutableLiveData<>();//current message content

    //public MutableLiveData<Integer> currentOrder = new MutableLiveData<>();//current message to transmit

    //********************************************
    //the fields below are used for saving the QSL
    private long messageStartTime = 0;//message start time
    private int sendReport = 0;//report I send to the other station
    private int sentTargetReport = -100;//
	


    private int receivedReport = 0;//report I received
    private int receiveTargetReport = -100;//signal report sent to the other station
	
	private boolean send73 = false;//73 already sent to the other station
	private boolean saveQso = false;//already saved
	
    //********************************************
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
    public MutableLiveData<ArrayList<FunctionOfTransmit>> mutableFunctions = new MutableLiveData<>();
	
	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	
	private final QsoSequencer sequencer = new QsoSequencer();

    private volatile FinalMessageCompletion.Reply lastFinal;
    private volatile FinalMessageCompletion.Reply selectedRetry;

    private final OnDoTransmitted onDoTransmitted;//usually used to turn PTT on/off
    
	
	//private final ExecutorService doTransmitThreadPool = Executors.newCachedThreadPool(); limit to 2 threads to avoid excessive memory use
	private final ExecutorService doTransmitThreadPool = Executors.newFixedThreadPool(2);

    private final DoTransmitRunnable doTransmitRunnable = new DoTransmitRunnable(this);


    private final Observer<Float> volumeObserver = volume -> {
        if (audioTrack != null && volume != null) audioTrack.setVolume(volume);
    };
    private final Observer<Float> powerObserver = power -> {
        if (power != null && currentMessage != null && power > 0) {
            mutableTransmittingMessage.postValue(String.format(" (%.0fHz) %s (%.1fw)",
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


        GeneralVariables.mutableVolumePercent.observeForever(volumeObserver);
        GeneralVariables.mutablePower.observeForever(powerObserver);

        restartTimer(); // create a 7.5 s or 15 s timer depending on isFT4
		
        
		setScoreWeight(); // set initial weights
    }
	public void setScoreWeight() {
		sequencer.setScoreWeight(GeneralVariables.autoFollowCQOrder);
	}
	

    /**
     * Transmit immediately
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    public void transmitNow() {
        if (GeneralVariables.myCallsign.length() < 3) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.callsign_error));
            return;
        }
        ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.adjust_call_target)
                , toCallsign.callsign));

        //reset the signal-report fields
		
		long slotLength = GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
		

        if (UtcTimer.getNowSequential() == sequential) {
			long slotOffset = UtcTimer.getSystemTime() % slotLength;
            if (slotOffset < latestStartMs()) {
                setTransmitting(false);
                doTransmit();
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
        if (GeneralVariables.phoneMode) return;
        //if (!activated) { if already transmitting, don't run again, to avoid OOM
		
		mutableSequential.postValue(sequential);//notify the transmit sequence changed
		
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
            if (selectedRetry != null && !eligibleRetry(selectedRetry)) {
                resetCqLocked();
                return;
            }
        }
        //check for blacklisted frequencies (WSPR-2); frequency = rig frequency + audio frequency
        if ((onDoTransmitted == null || !onDoTransmitted.validatesTransmitRf())
                && BaseRigOperation.checkIsWSPR2(
                GeneralVariables.band + Math.round(GeneralVariables.getBaseFrequency()))) {
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.use_wspr2_error)
                    , BaseRigOperation.getFrequencyAllInfo(GeneralVariables.band)));
            setActivated(false);
            return;
        }
        
		
        if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG) {
            Runnable completed;
            synchronized (qsoLock) {
                completed = functionOrder == 4 || functionOrder == 5 ? completeLocked() : null;
            }
            if (completed != null) completed.run();
        }

        doTransmitThreadPool.execute(doTransmitRunnable);
		
        mutableFunctions.postValue(functionList);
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
        mutableToCallsign.postValue(target);
        mutableSequential.postValue(sequential);
        generateFun();
        mutableFunctionOrder.postValue(order);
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
        synchronized (qsoLock) {
            if (toCallsign == null || toCallsign.callsign == null)
                return new Ft8Message("CQ", GeneralVariables.myCallsign, GeneralVariables.getMyMaidenhead4Grid());
            return getFunctionCommand(order, toCallsign.callsign);
        }
    }

    private Ft8Message getFunctionCommand(int order, String toCallsignStr) {
        switch (order) {
            //transmit mode 1, BG7YOY BG7YOZ OL50
            case 1:
                //resetTargetReport();//reset the report sent to the other station to -100
				//return new Ft8Message(1, 0, toCallsign.callsign, GeneralVariables.myCallsign
				return new Ft8Message(1, 0, toCallsignStr, GeneralVariables.myCallsign
                        , GeneralVariables.getMyMaidenhead4Grid());		
            //transmit mode 2, BG7YOY BG7YOZ -10
            case 2:
				if (toCallsign != null) {
					sentTargetReport = toCallsign.snr;
					//return new Ft8Message(1, 0, toCallsign.callsign
					return new Ft8Message(1, 0, toCallsignStr
							, GeneralVariables.myCallsign, toCallsign.getSnr());	
				}else {
					Log.e(TAG, "toCallsign is null in case 2");
					sentTargetReport = -100;  // default
					return new Ft8Message(1, 0, toCallsignStr, GeneralVariables.myCallsign, "-10"); // send a default report
				}

				
            //transmit mode 3, BG7YOY BG7YOZ R-10
            case 3:
				if (toCallsign != null) {
					sentTargetReport = toCallsign.snr;
					//return new Ft8Message(1, 0, toCallsign.callsign
					return new Ft8Message(1, 0, toCallsignStr
							, GeneralVariables.myCallsign, "R" + toCallsign.getSnr());		
				}else {
					    Log.e(TAG, "toCallsign is null in case 3");
						sentTargetReport = -100;
						return new Ft8Message(1, 0, toCallsignStr, GeneralVariables.myCallsign, "R-10");// send a default report
				}
				
            //transmit mode 4, BG7YOY BG7YOZ RRR
            case 4:
                //return new Ft8Message(1, 0, toCallsign.callsign
				return new Ft8Message(1, 0, toCallsignStr
                        , GeneralVariables.myCallsign, "RR73");		
            //transmit mode 5, BG7YOY BG7YOZ 73
            case 5:
                //return new Ft8Message(1, 0, toCallsign.callsign
				return new Ft8Message(1, 0, toCallsignStr
                        , GeneralVariables.myCallsign, "73");
						
            //transmit mode 6, CQ BG7YOZ OL50
            case 6:
                //resetTargetReport();//reset sent and received signal reports to -100
                Ft8Message msg = new Ft8Message(1, 0, "CQ", GeneralVariables.myCallsign
                        , GeneralVariables.getMyMaidenhead4Grid());
                msg.modifier = GeneralVariables.toModifier;

                return msg;
        }

        return new Ft8Message("CQ", GeneralVariables.myCallsign
                , GeneralVariables.getMyMaidenhead4Grid());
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
		
        mutableFunctions.postValue(functionList);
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

    private static final class TransmittedFrequency {
        final String target;
        final long hz;

        TransmittedFrequency(String target, long hz) {
            this.target = target;
            this.hz = hz;
        }
    }

    private volatile TransmittedFrequency lastTransmitFrequency;

    private Long transmittedRfFor(String target) {
        TransmittedFrequency last = lastTransmitFrequency;
        return last == null || !java.util.Objects.equals(target, last.target) ? null : last.hz;
    }

    private void playFT8Signal(Ft8Message msg, int sentOrder, boolean sentFreeText, long revision,
                               float localTxTone,
                               radio.yl3ask.ft8yl.radio.RadioController.Plan localPlan) {
        final String sentTarget = msg.getCallsignTo();
		
		final int thisPlayback = playbackId.incrementAndGet();
		if (audioTrack != null) {
			LogExt.e(TAG, "⚠ Previous AudioTrack not cleared, forcing release");
			audioTrack.release();
			audioTrack = null;
		}
		
		
		boolean isFT4 = GeneralVariables.isFT4; // depends on the current mode
		
		if(isFT4)
			LogExt.d(TAG, "--------------playFT4Signal-----------");
		else
			LogExt.d(TAG, "--------------playFT8Signal-----------");
		
        if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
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
                if (!activated || !isTransmitting || Thread.currentThread().isInterrupted())
                    throw new java.io.IOException("Transmission cancelled");
                // The audio goes on air at the transmit delay into the slot this TX is for; it can
                // start up to 50 ms before that slot's boundary, or a little after it.
                long slotMs = isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
                long utc = UtcTimer.getSystemTime();
                long onAir = android.os.SystemClock.elapsedRealtime()
                        + Math.round((double) utc / slotMs) * slotMs + GeneralVariables.transmitDelay - utc;
                // Progress starts after acknowledged PTT and the first successful audio send.
                onDoTransmitted.onTransmitDigibrig(samples, GeneralVariables.pttDelay, plan,
                        new java.util.function.IntConsumer() {
                            private boolean published;
                            @Override public void accept(int percent) {
                                transmitPercent = percent;
                                if (published) return;
                                published = true;
                                radio.yl3ask.ft8yl.spectrum.TxSpectrogram.publish(samples, 48000, txTone, isFT4,
                                        txDial - plan.state.rxHz, usesSplit(plan), onAir);
                            }
                        });
                lastTransmitFrequency = new TransmittedFrequency(sentTarget, Math.round(txDial + (double) txTone));
                onDoTransmitted.onBeforeTransmit(msg, sentOrder);
                if (sentOrder == 4 || sentOrder == 5) {
                    Runnable completed;
                    synchronized (qsoLock) {
                        completed = revision == selection && isSameTransmitTarget(sentOrder, sentTarget) ? completeLocked() : null;
                    }
                    if (completed != null) completed.run();
                }
                finishFinal73(sentOrder, sentTarget, sentFreeText, msg, revision);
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

        if (GeneralVariables.connectMode == ConnectMode.NETWORK) {//network mode does not play audio
            Log.d(TAG, "playFT8Signal: network TX, waiting for audio to send.");


            if (onDoTransmitted != null) {//handle audio data, can be sent to ICOM network mode
                onDoTransmitted.onTransmitByWifi(msg);
            }


			long now = android.os.SystemClock.elapsedRealtime();
			int maxDuration = GeneralVariables.isFT4 ? 5500 : 13100; // FT4 audio is about 4.5 s; use 5.5 s to be safe
			
            while (isTransmitting) {//wait for audio packets to finish sending before exiting, to trigger afterTransmitting
                try {
                    Thread.sleep(1);
					long current = android.os.SystemClock.elapsedRealtime() - now;
                    //if (current > 13100) {//actual transmit duration
					if (current > maxDuration) {//actual transmit duration
                        isTransmitting = false;
                        break;
                    }
                } catch (InterruptedException e) {
                    e.printStackTrace();
                }
            }
            Log.d(TAG, "playFT8Signal: network audio send finished.");
            afterPlayAudio();
            return;
        }

        //sound card mode
		// PlayFT8
        float[] buffer;
        //buffer = GenerateFT8.generateFt8(msg, GeneralVariables.getBaseFrequency()

		int sampleRate = GeneralVariables.audioSampleRate;				
		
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
                , GeneralVariables.audioOutput32Bit ? "Float32" : "Int16"
                , GeneralVariables.audioSampleRate));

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
        myFormat = new AudioFormat.Builder().setSampleRate(GeneralVariables.audioSampleRate)
                .setEncoding(GeneralVariables.audioOutput32Bit ? //float vs int
                        AudioFormat.ENCODING_PCM_FLOAT : AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        int mySession = 0;

        audioTrack = new AudioTrack(attributes, myFormat
                , GeneralVariables.audioOutput32Bit ? GeneralVariables.audioSampleRate * 15 * 4
                : GeneralVariables.audioSampleRate * 15 * 2//float vs int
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
					(AudioManager) GeneralVariables.getMainContext()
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
        if (GeneralVariables.audioOutput32Bit) {
            writeResult = audioTrack.write(buffer, 0, buffer.length
                    , AudioTrack.WRITE_NON_BLOCKING);
        } else {
            short[] audio_data = float2Short(buffer);
            writeResult = audioTrack.write(audio_data, 0, audio_data.length
                    , AudioTrack.WRITE_NON_BLOCKING);
        }

        if (buffer.length > writeResult) {
            Log.e(TAG, String.format("Playback buffer short: %d--->%d", buffer.length, writeResult));
        }

        //check the write result; on error, release resources right away
        if (writeResult == AudioTrack.ERROR_INVALID_OPERATION
                || writeResult == AudioTrack.ERROR_BAD_VALUE
                || writeResult == AudioTrack.ERROR_DEAD_OBJECT
                || writeResult == AudioTrack.ERROR) {
			ToastMessage.show("TX failed: audio write error (code=" + writeResult + ")");
            Log.e(TAG, String.format("Playback error: %d", writeResult));
			GeneralVariables.log(TAG, "TX failed: AudioTrack write error (code=" + writeResult + ")");
            afterPlayAudio();
            return;
        }

        final int playbackSamples = Math.min(buffer.length, writeResult);
        audioTrack.setPositionNotificationPeriod(Math.max(1, sampleRate / 4));
        // A short write never reaches buffer.length; mark the end of what was actually queued.
        audioTrack.setNotificationMarkerPosition(Math.max(1, playbackSamples));
        audioTrack.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
            @Override
            public void onMarkerReached(AudioTrack audioTrack) {
                if (localPlan != null)
                    lastTransmitFrequency = new TransmittedFrequency(sentTarget, Math.round(localPlan.rfHz));
                afterPlayAudio();
                finishFinal73(sentOrder, sentTarget, sentFreeText, msg, revision);
            }

            @Override
            public void onPeriodicNotification(AudioTrack track) {
                if (FT8TransmitSignal.this.audioTrack == track && isTransmitting && playbackSamples > 0)
                    transmitPercent = (int) Math.min(100L, 100L * track.getPlaybackHeadPosition() / playbackSamples);
            }
        });
        if (!isTransmitting) {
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
				audioTrack.setVolume(GeneralVariables.volumePercent);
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

    private boolean isSameTransmitTarget(int sentOrder, String sentTarget) {
        return functionOrder == sentOrder && toCallsign != null && sentTarget != null
                && sentTarget.equals(toCallsign.callsign);
    }

    private static int slotDuration(boolean ft4) {
        return ft4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
    }

    private boolean eligibleRetry(FinalMessageCompletion.Reply reply) {
        return reply != null && activated && !transmitFreeText && !GeneralVariables.phoneMode
                && reply.eligible(UtcTimer.getSystemTime(), GeneralVariables.band,
                        slotDuration(GeneralVariables.isFT4), sequential, GeneralVariables.noReplyLimit);
    }

    private void finishFinal73(int sentOrder, String sentTarget, boolean sentFreeText, Ft8Message sent, long revision) {
        synchronized (qsoLock) {
            if (revision != selection) return;
            String currentTarget = toCallsign == null ? null : toCallsign.callsign;
            if (!FinalMessageCompletion.shouldReturnToCq(sentOrder, sentTarget, sentFreeText,
                    functionOrder, currentTarget)) return;
            int attempts = selectedRetry == null ? 1 : selectedRetry.sent + 1;
            candidates.remove(sentTarget);
            resetCqLocked();
            if (activated) lastFinal = new FinalMessageCompletion.Reply(sentTarget, sent.band,
                    sent.getSlotStartUtc(), slotDuration(sent.signalFormat == FT8Common.FT4_MODE), attempts);
            mutableFunctionOrder.postValue(functionOrder);
        }
        prestageDigibrig();
    }

    // A repeat is a courtesy reply for an already logged QSO. It never enters the caller queue.
    private boolean retryFinal73(ArrayList<Ft8Message> messages) {
        FinalMessageCompletion.Reply previous = lastFinal;
        if (previous == null || !eligibleRetry(previous) || functionOrder != 6
                || toCallsign == null || !"CQ".equals(toCallsign.callsign)) return false;
        for (Ft8Message m : messages) {
            if (!previous.matches(m.getCallsignFrom(), GeneralVariables.checkIsMyCallsign(m.getCallsignTo()),
                    m.extraInfo == null ? null : m.extraInfo.trim(), m.band, m.getSlotStartUtc(),
                    slotDuration(m.signalFormat == FT8Common.FT4_MODE))) continue;
            if (lastFinal != previous || forceOnce || !eligibleRetry(previous)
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
        mutableIsTransmitting.postValue(false);
    }

    private void afterPlayAudio() {
        radio.yl3ask.ft8yl.spectrum.TxSpectrogram.clear();
        if (onDoTransmitted != null) {
            onDoTransmitted.onAfterTransmit(getFunctionCommand(functionOrder), functionOrder);
        }
        isTransmitting = false;
        mutableIsTransmitting.postValue(false);
        if (audioTrack != null) {
            audioTrack.release();
            audioTrack = null;
        }
    }

    //actions when the QSO succeeds
    /** Claim the contact once and capture its reports before the target can change. */
    private Runnable completeLocked() {
        if (toCallsign == null) return null;
        candidates.remove(toCallsign.callsign);
        if (saveQso) return null;
        saveQso = true;
        if (messageStartTime == 0) messageStartTime = UtcTimer.getSystemTime();

        // The decode thread trims this list concurrently; indexing it live could throw and lose the QSO.
        Object[] sent;
        synchronized (GeneralVariables.transmitMessages) { sent = GeneralVariables.transmitMessages.toArray(); }
        //look up signal reports from history
        //reports are handled here because the saved report often differs from the one actually exchanged in the QSO.
        //go through the reports received from the other station
        for (int i = sent.length - 1; i >= 0; i--) {
            Ft8Message message = (Ft8Message) sent[i];
            if (message == null) continue;
            if ((GeneralVariables.checkFun3(message.extraInfo)
                    || GeneralVariables.checkFun2(message.extraInfo))
                    && (message.callsignFrom.equals(toCallsign.callsign)
                    && GeneralVariables.checkIsMyCallsign(message.callsignTo))) {
                receiveTargetReport = getReportFromExtraInfo(message.extraInfo);
                break;
            }
        }
        //go through the reports I sent to the other station
        for (int i = sent.length - 1; i >= 0; i--) {
            Ft8Message message = (Ft8Message) sent[i];
            if (message == null) continue;
            if ((GeneralVariables.checkFun3(message.extraInfo)
                    || GeneralVariables.checkFun2(message.extraInfo))
                    && (message.callsignTo.equals(toCallsign.callsign)
                    && GeneralVariables.checkIsMyCallsign(message.callsignFrom))) {
                sentTargetReport = getReportFromExtraInfo(message.extraInfo);
                break;
            }
        }


        String station = toCallsign.callsign;
        String me = GeneralVariables.myCallsign;
        String grid = GeneralVariables.getMyMaidenhead4Grid();
        String mode = GeneralVariables.isFT4 ? "FT4" : "FT8";
        long start = messageStartTime, end = UtcTimer.getSystemTime(), band = GeneralVariables.band;
        int tx = sentTargetReport != -100 ? sentTargetReport : sendReport;
        int rx = receiveTargetReport != -100 ? receiveTargetReport : receivedReport;
        int tone = Math.round(currentTxFrequency);
        Long rf = transmittedRfFor(station);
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
        mutableFunctions.postValue(functionList);
    }

    /**
     * Find the number of the other station's reply in this message list; -1 if none
     *
     * @param messages message list
     * @return message number
     */
    private int checkFunctionOrdFromMessages(ArrayList<Ft8Message> messages) {
		int retVal=-1;
		
		// handle replies from my current call target first; only when there is none, pick up other stations' CQs
		
		if (toCallsign != null && toCallsign.callsign!=null ) { // if there is no current call target, return the default -1

			for (int i = messages.size() - 1; i >= 0; i--) 
			{
				Ft8Message ft8Message = messages.get(i);
				
				LogExt.d(TAG, String.format("Parsing message: from=%s → to=%s , me=%s, target=%s",
					ft8Message.getCallsignFrom(), ft8Message.getCallsignTo(), GeneralVariables.myCallsign, toCallsign.callsign));

				if (ft8Message.getSequence() == sequential) continue;

				if (SignalReportSelection.observeReply(toCallsign, ft8Message.getCallsignFrom(),
						GeneralVariables.checkIsMyCallsign(ft8Message.getCallsignTo()),
						ft8Message.getSequence(), sequential, ft8Message.snr))
				{
					//--TODO ----check whether the start time is 0; if so, fill it in, since some calls skip the first step
					LogExt.d(TAG, "================= addressed to me---");

					if (GeneralVariables.checkFun3(ft8Message.extraInfo) ||
							 GeneralVariables.checkFun2(ft8Message.extraInfo)) 
					{
						//take the signal report from the message; if invalid (-100), take the report in the message
						receivedReport = getReportFromExtraInfo(ft8Message.extraInfo);
						receiveTargetReport=receivedReport; //save the report the other station gave me
				 
						if (receivedReport == -100) 
						{//if invalid, take the report from the message
							receivedReport = ft8Message.report;
						}
					}
					
					sendReport = ft8Message.snr;
					
					
					retVal = GeneralVariables.checkFunOrder(ft8Message);//check the message number
					
					
					//	//Log.d(TAG, "✅ Both sides exchanged reports, treat the QSO as complete");
					//}

					LogExt.d(TAG, "Yes");
					
					
					break;
				} // addressed to me
				else{
					Log.d(TAG, "================= not addressed to me--- Ret:"+GeneralVariables.checkFunOrder(ft8Message));//check the message number
					
				}
			} // ---- For
			
		}
        return retVal;
    }

    /**
     * Get the other station's signal report from the extra info; -100 on failure
     *
     * @param extraInfo extra info
     * @return signal report
     */
    private int getReportFromExtraInfo(String extraInfo) {
        String s = extraInfo.replace("R", "").trim();
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -100;
        }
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
        String me = GeneralVariables.myCallsign;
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
            if (revision != selection || slot != sequential) return;
            long now = UtcTimer.getSystemTime();
            candidates.dropExpired(now);
            for (Ft8Message msg : messages) {
                String to = msg.getCallsignTo();
                candidates.dropMovedOn(msg.getCallsignFrom(), to,
                        to != null && GeneralVariables.checkIsMyCallsign(to));
            }
            if (!receiving) return;
            int reply = checkFunctionOrdFromMessages(messages);
            Ft8Message best = chooseLocked(messages, grids, me, now);
            completed = advanceLocked(messages, reply, best);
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
        GeneralVariables.SendtoSSE_field("maxretry", String.valueOf(GeneralVariables.noReplyLimit));
    }

    private Ft8Message chooseLocked(List<Ft8Message> messages, Map<Ft8Message, String> grids,
                                    String me, long now) {
        String myGrid = GeneralVariables.getMyGrid();
        String target = toCallsign == null ? null : toCallsign.callsign;
        for (int pass = 0; pass <= 10; pass++) {
            Ft8Message best = null;
            double highest = 0;
            for (int i = messages.size() - 1; i >= 0; i--) {
                Ft8Message msg = messages.get(i);
                String from = msg.getCallsignFrom();
                if (followsStation(toCallsign) && from.equals(target) && msg.freq_hz > 0
                        && Math.abs(currentTxFrequency - msg.freq_hz) > 1) {
                    useTxFrequency(msg.freq_hz);
                    toCallsign.frequency = msg.freq_hz;
                }
                if (!grids.containsKey(msg) || QsoSequencer.ignores(msg, target, failed.contains(from))) continue;
                int order = QsoSequencer.heardOrder(msg);
                if (QsoSequencer.callsMe(msg, me)) {
                    candidates.offer(new CandidateQueue.Caller(from, order, msg.freq_hz, msg.getSequence(),
                            msg.snr, msg.getmaidenGrid(), msg.getMessageText(), now));
                    failed.remove(from);
                }
                if (order == 4 && "RR73".equalsIgnoreCase(msg.extraInfo.trim())
                        && GeneralVariables.checkIsMyCallsign(msg.getCallsignTo())) continue;
                double score = sequencer.score(msg, order, msg.snr, grids.get(msg), myGrid, me);
                if (GeneralVariables.autoFollowCQ && score > highest) {
                    highest = score;
                    best = msg;
                }
            }
            if (best != null || failed.isEmpty() || !GeneralVariables.autoFollowCQ) return best;
            failed.remove(0);
        }
        return null;
    }

    private Runnable advanceLocked(ArrayList<Ft8Message> messages, int reply, Ft8Message best) {
        if (forceOnce) {
            forceOnce = false;
            return null;
        }
        if (selectedRetry != null) {
            if (eligibleRetry(selectedRetry)) return null;
            resetCqLocked();
        }
        if (retryFinal73(messages)) return null;
        lastFinal = null;
        if (toCallsign == null) {
            resetCqLocked();
            return null;
        }
        if (reply == -1 && !isCQ(toCallsign.callsign)) noReplyCount++;
        if (reply == -1 && QsoSequencer.givesUp(noReplyCount, GeneralVariables.noReplyLimit)) {
            String station = toCallsign.callsign;
            if (!failed.contains(station)) failed.add(station);
            candidates.remove(station);
            resetCqLocked();
            if (best == null && candidates.size() == 0) return null;
        }

        Runnable completed = null;
        QsoSequencer.Step step;
        int bestOrder = best == null ? 0 : QsoSequencer.orderWithUs(best, QsoSequencer.heardOrder(best));
        if (isCQ(toCallsign.callsign)) {
            step = QsoSequencer.whileCallingCq(best != null, bestOrder, candidates.size() == 0);
        } else if (reply != -1) {
            functionOrder = reply + 1;
            if (QsoSequencer.logsQso(reply, saveQso)) completed = completeLocked();
            step = QsoSequencer.afterReply(reply, candidates.size() == 0);
        } else {
            step = QsoSequencer.withoutReply(functionOrder, candidates.size() == 0);
        }
        switch (step) {
            case CALL_QUEUED:
                CandidateQueue.Caller caller = candidates.poll();
                selectLocked(new TransmitCallsign(0, 0, caller.station, caller.frequency,
                        caller.sequence, caller.snr), caller.order + 1, caller.grid);
                break;
            case CALL_BEST:
                selectLocked(new TransmitCallsign(0, 0, best.getCallsignFrom(), best.freq_hz,
                        best.getSequence(), best.snr), QsoSequencer.callOrder(bestOrder), best.getmaidenGrid());
                break;
            case ADVANCE:
                noReplyCount = 0;
                setOrderLocked(functionOrder);
                mutableFunctionOrder.postValue(functionOrder);
                break;
            case KEEP_CALLING:
                generateFun();
                mutableToCallsign.postValue(toCallsign);
                mutableFunctionOrder.postValue(functionOrder);
                break;
            case RETURN_TO_CQ:
                resetCqLocked();
                break;
        }
        return completed;
    }

    public boolean isSynFrequency() {
        return GeneralVariables.synFrequency;
    }


    public boolean isActivated() {
        return activated;
    }

    public void setActivated(boolean activated) {
        if (activated && GeneralVariables.phoneMode) return;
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
        mutableIsActivated.postValue(activated);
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
        if (transmitting && GeneralVariables.phoneMode) return;
        if (GeneralVariables.myCallsign.length() < 3 && transmitting) {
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
            if (onDoTransmitted != null && (hadAudio || (wasTransmitting && GeneralVariables.connectMode != ConnectMode.DIGIBRIG)))
                onDoTransmitted.onAfterTransmit(getFunctionCommand(functionOrder), functionOrder);
        }
        mutableIsTransmitting.postValue(transmitting);
    }

    public void restTransmittingAndChangeSeq() {
        if (GeneralVariables.myCallsign != null && GeneralVariables.myCallsign.length() >= 3) selectSlot((UtcTimer.getNowSequential() + 1) % 2);
    }

    private void resetTargetReport() {
        lastFinal = selectedRetry = null;
        receiveTargetReport = sentTargetReport = -100;
        send73 = false;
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
        String me = GeneralVariables.myCallsign;
        int i3 = me == null || me.length() < 3 ? 1 : GenerateFT8.checkI3ByCallsign(me);
        selectLocked(new TransmitCallsign(i3, 0, "CQ", sequential), 6, "");
    }

    public void callToCallSign(String station, int otherSlot, boolean next, int snr, float frequency) {
        if (GeneralVariables.myCallsign == null || GeneralVariables.myCallsign.length() < 3) {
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
        if (GeneralVariables.myCallsign == null || GeneralVariables.myCallsign.length() < 3) {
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
        if (GeneralVariables.myCallsign == null || GeneralVariables.myCallsign.length() < 3) return;
        synchronized (qsoLock) {
            if (toCallsign == null || isCQ(toCallsign.callsign)) return;
            boolean forced = forceOnce;
            callLocked(toCallsign.callsign, toCallsign.snr, GeneralVariables.getBaseFrequency());
            forceOnce = forced;
        }
        prestageDigibrig();
    }

    private void callLocked(String station, int snr, float frequency) {
        int i3 = GenerateFT8.checkI3ByCallsign(GeneralVariables.myCallsign);
        float tone = GeneralVariables.synFrequency && frequency > 0 ? frequency : GeneralVariables.getBaseFrequency();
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

        public DoTransmitRunnable(FT8TransmitSignal transmitSignal) {
            this.transmitSignal = transmitSignal;
        }

        @SuppressLint("DefaultLocale")
        @Override
        public void run() {
            Ft8Message msg;
            int order, attempt;
            boolean free;
            long revision;
            synchronized (qsoLock) {
                revision = selection;
                order = functionOrder;
                free = transmitFreeText;
                attempt = selectedRetry == null ? noReplyCount + 1 : selectedRetry.sent + 1;
                if (order == 1 || order == 2 || messageStartTime == 0) messageStartTime = UtcTimer.getSystemTime();
                if (free) {
                    msg = new Ft8Message("CQ", GeneralVariables.myCallsign, freeText);
                    msg.i3 = msg.n3 = 0;
                } else {
                    msg = getFunctionCommand(order);
                }
                msg.modifier = GeneralVariables.toModifier;
                msg.freq_hz = currentTxFrequency;
                msg.band = GeneralVariables.band;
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
                if (!activated || digibrigTxThread != null) return;
                // The wait can carry a mid-slot start past the point where the audio still fits.
                if (waited && (UtcTimer.getNowSequential() != sequential || UtcTimer.getSystemTime()
                        % (GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND
                        : FT8Common.FT8_SLOT_TIME_MILLISECOND) >= latestStartMs())) return;
                digibrigTxThread = Thread.currentThread();
            }
            try {
            float localTxTone = msg.freq_hz;
            radio.yl3ask.ft8yl.radio.RadioController.Plan localPlan = null;
            if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG && transmitSignal.onDoTransmitted != null) {
                try {
                    localPlan = transmitSignal.onDoTransmitted.onPrepareLocalTransmit(msg.band, localTxTone);
                    if (localPlan != null) localTxTone = localPlan.audioHz;
                    if (!activated || Thread.currentThread().isInterrupted()) return;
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
                cancelled = !activated;
                if (!cancelled) {
                    transmitPercent = -1;
                    transmitSignal.isTransmitting = true;
                }
            }
            if (cancelled) {
                if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG && onDoTransmitted != null)
                    onDoTransmitted.onAfterTransmit(msg, order);
                return;
            }
            transmitSignal.mutableIsTransmitting.postValue(true);


			// show the transmit message
			//if(GeneralVariables.Power>0)
			//	transmitSignal.mutableTransmittingMessage.postValue(String.format(" (%.0fHz) %s (%.1fw)"
			//			, GeneralVariables.getBaseFrequency()
			//else				
				transmitSignal.mutableTransmittingMessage.postValue(String.format(" (%.0fHz) %s"
						//, GeneralVariables.getBaseFrequency()
						, currentTxFrequency
						, msg.getMessageText()));
					
					
			LogExt.d(TAG ,  " TX start Ord:"+order+String.format(" TX:(%.0fHz) %s Cnt=%d/%d"
                    //, GeneralVariables.getBaseFrequency()
					, currentTxFrequency
                    , msg.getMessageText() ,attempt, GeneralVariables.noReplyLimit) );
			
			//mutableSequential.postValue(toCallsign.sequential^1);//notify the transmit sequence changed
			
			GeneralVariables.SendtoSSE_field("cq",msg.getMessageText());	
			GeneralVariables.SendtoSSE_field("maxretry",String.valueOf(GeneralVariables.noReplyLimit));			

            long delay = 0;
            if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG)
                delay = Math.max(500, GeneralVariables.transmitDelay + GeneralVariables.pttDelay);
				

            //the rig may need some delay, so the timing is not exact
            try {//give the rig 100 ms to respond
                Thread.sleep(delay); //after the PTT command, give the rig time to respond, default 100 ms (set in Config)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
                    transmitSignal.finishDigibrigTransmission();
                    return;
                }
            }

            if (!activated || !isTransmitting || Thread.currentThread().isInterrupted()) {
                if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG) afterPlayAudio();
                return;
            }
            try {
                transmitSignal.playFT8Signal(msg, order, free, revision, localTxTone, localPlan);
            } catch (RuntimeException error) {
                if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG) afterPlayAudio();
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
		long slotMs = GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
		return activated && currentMessage == msg && UtcTimer.getNowSequential() == sequential
				&& UtcTimer.getSystemTime() % slotMs < latestStartMs();
	}

	/** Milliseconds until the current slot's latest start; 0 once it has passed. */
	public long msUntilLatestStart() {
		long slotMs = GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
		return Math.max(0, latestStartMs() - UtcTimer.getSystemTime() % slotMs);
	}

	private static long latestStartMs() {
		return GeneralVariables.connectMode == ConnectMode.DIGIBRIG ? 1500
				: GeneralVariables.isFT4 ? 1900 : 2500;
	}

	/** Stops the slot timer and transmit workers for good; call after setActivated(false). */
	public void dispose() {
        GeneralVariables.mutableVolumePercent.removeObserver(volumeObserver);
        GeneralVariables.mutablePower.removeObserver(powerObserver);
		if (transmitSlotTimer != null) {
			transmitSlotTimer.stop();
			transmitSlotTimer = null;
		}
		// shutdown, not shutdownNow: a running worker still owns its PTT release.
		doTransmitThreadPool.shutdown();
	}

	public void restartTimer() {
			int slotLen = GeneralVariables.isFT4
					? FT8Common.FT4_SLOT_TIME_MILLISECOND
					: FT8Common.FT8_SLOT_TIME_MILLISECOND;
			if (transmitSlotTimer != null && timerSlotLen == slotLen) return;

			if (transmitSlotTimer != null) {
				transmitSlotTimer.stop();
			}
			sequential = (UtcTimer.getNowSequential() + 1) % 2;
			mutableSequential.setValue(sequential);
			timerSlotLen = slotLen;

			transmitSlotTimer = new UtcTimer(slotLen, new OnUtcTimer() {
				@Override
				public void doOnSecTimer(long utc) {
					if (GeneralVariables.isLaunchSupervisionTimeout()) {
						setActivated(false);
						return;
					}

					if (UtcTimer.sequential(utc) == sequential && activated) {
						if (GeneralVariables.myCallsign.length() < 3) {
							ToastMessage.show(GeneralVariables.getStringFromResource(R.string.callsign_error));
							return;
						}
						doTransmit();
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
                m.callToHash10, m.callToHash12, m.callToHash22, tone, ft4);
    }

    /** Prepare CAT asynchronously before the transmit slot when settings change. */
    public void prestageDigibrig() {
        long receiveDial = GeneralVariables.band;
        if (!activated || isTransmitAudioActive() || GeneralVariables.connectMode != ConnectMode.DIGIBRIG
                || onDoTransmitted == null || receiveDial <= 0) return;
        float tone = currentTxFrequency;
        int audioHz = Math.round(tone);
        if (audioHz >= 200 && audioHz <= 3000) {
            Ft8Message message = transmitFreeText
                    ? new Ft8Message("CQ", GeneralVariables.myCallsign, freeText)
                    : getFunctionCommand(functionOrder);
            if (transmitFreeText) { message.i3 = 0; message.n3 = 0; }
            message.modifier = GeneralVariables.toModifier;
            boolean ft4 = GeneralVariables.isFT4;
            Object key = waveformKey(message, tone, ft4);
            preparedWaveforms.prepare(key, tone, ft4,
                    (frequency, mode) -> Ft8DecodedMessage.generateFt8(message, frequency, 48000, mode));
            onDoTransmitted.onPrestageDigibrig(receiveDial, audioHz);
        }
    }

	// depending on the current call state, check whether the audio frequency needs adjusting
	private void updateTxFrequencyForCurrentState() {
		if (toCallsign == null || "CQ".equalsIgnoreCase(toCallsign.callsign)) {
			useTxFrequency(GeneralVariables.getBaseFrequency());
		} else {
			if (followsStation(toCallsign)) {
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
