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

import java.util.stream.Collectors;

import android.os.Handler;
import android.os.Looper;


public class FT8TransmitSignal {
    private static final String TAG = "FT8TransmitSignal";

    private boolean transmitFreeText = false;
    private String freeText = "FREE TEXT";

	private Ft8Message currentMessage; //current message
	
    //private final DatabaseOpr databaseOpr;//database for config and related data
	private static DatabaseOpr databaseOpr;//database for config and related data
	
    private TransmitCallsign toCallsign;//target callsign
    public MutableLiveData<TransmitCallsign> mutableToCallsign = new MutableLiveData<>();

    private int functionOrder = 6;
    public MutableLiveData<Integer> mutableFunctionOrder = new MutableLiveData<>();//changes of the message order
    private volatile boolean activated = false;//whether transmitting is enabled
    public MutableLiveData<Boolean> mutableIsActivated = new MutableLiveData<>();
    public int sequential;//transmit sequence (slot)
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
    private long messageEndTime = 0;//message end time
    private String toMaidenheadGrid = "";//target's grid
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
        FinalMessageCompletion.Reply retry = selectedRetry;
        if (retry != null && !eligibleRetry(retry)) {
            resetToCQ();
            mutableFunctionOrder.postValue(functionOrder);
            return;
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
        
		
		if( GeneralVariables.connectMode != ConnectMode.DIGIBRIG && (functionOrder==4 || functionOrder==5)  ) // RR73 or 73 sent, done. Originally 4,5; changed to 3,4 to speed up
		{
				
				if( !saveQso){ // check later: how to handle 4/5 picked manually without any report received
					LogExt.d(TAG, "4,5 ----doTransmit() TX done, TX time logged (doTransmit)" ); //RR73/RRR, 73
					doComplete();//save to the database
				}
				
				// also remove completed calls from the candidate list
				GeneralVariables.delOneCandidateInfo_CQME(toCallsign.callsign);
		}
		
		
        doTransmitThreadPool.execute(doTransmitRunnable);
		
        mutableFunctions.postValue(functionList);
    }

    /**
     * Set up the call and build the transmit message list
     *
     * @param transmitCallsign target callsign
     * @param functionOrder    message order
     * @param toMaidenheadGrid target grid
     */
    @SuppressLint("DefaultLocale")
    //@RequiresApi(api = Build.VERSION_CODES.N)
    public void setTransmit(TransmitCallsign transmitCallsign
            , int functionOrder, String toMaidenheadGrid) {

		//saveQso = false; // just in case, reset the QSO-saved flag when transmitting
		
        messageStartTime = 0;//reset the start time
		
		if (transmitCallsign == null) {
			LogExt.e(TAG, "setTransmit: callsign object is empty, abort setting transmit");
			return;
		}

        lastFinal = selectedRetry = null;
        Log.d(TAG, "Preparing TX data (setTransmit)...");
        if (GeneralVariables.checkFun1(toMaidenheadGrid)) {
            this.toMaidenheadGrid = toMaidenheadGrid;
        } else {
            this.toMaidenheadGrid = "";
        }
        if (transmitCallsign.callsign != null && !transmitCallsign.callsign.isEmpty()
                && !"CQ".equalsIgnoreCase(transmitCallsign.callsign))
            removeQueuedCandidate(transmitCallsign.callsign);
        mutableToCallsign.postValue(transmitCallsign);//set the call target (report, sequence, frequency, callsign)
        toCallsign = transmitCallsign;//set the call target

        //mutableToCallsign.postValue(toCallsign);//set the call target

        if (functionOrder == -1) {//this is a reply message
            //here toMaidenheadGrid holds extraInfo
			
            this.functionOrder = GeneralVariables.checkFunOrderByExtraInfo(toMaidenheadGrid) + 1;

			
            if (this.functionOrder == 6) {//if already at 73, switch to message 1
                this.functionOrder = 1;
            }
        } else {
            this.functionOrder = functionOrder;//current message number
        }

		// set the call frequency
		// check whether the audio frequency needs to change
		updateTxFrequencyForCurrentState();

		
        //mutableSequential.postValue(GeneralVariables.ft8TransmitSignal.sequential^1);//notify the transmit sequence changed
		mutableSequential.postValue(sequential);
		
        generateFun();
        mutableFunctionOrder.postValue(this.functionOrder); // the parameter may be -1 (keep the current step)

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
		if (toCallsign == null || toCallsign.callsign == null) {
			Log.e(TAG, "getFunctionCommand: toCallsign is null, using default CQ message");
			return new Ft8Message("CQ", GeneralVariables.myCallsign, GeneralVariables.getMyMaidenhead4Grid());
		}
		return getFunctionCommand(order,toCallsign.callsign);

	}
	
    public Ft8Message getFunctionCommand(int order,String toCallsignStr) {
		String resu="";
		
		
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
    public void generateFun() {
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

    private void playFT8Signal(Ft8Message msg, float localTxTone,
                               radio.yl3ask.ft8yl.radio.RadioController.Plan localPlan) {
        final int sentOrder = functionOrder;
        final String sentTarget = msg.getCallsignTo();
        final boolean sentFreeText = transmitFreeText;
		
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
                if ((sentOrder == 4 || sentOrder == 5) && !saveQso
                        && isSameTransmitTarget(sentOrder, sentTarget)) doComplete();
                finishFinal73(sentOrder, sentTarget, sentFreeText, msg);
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
                finishFinal73(sentOrder, sentTarget, sentFreeText, msg);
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

    /**
     * Actions after audio playback, including the onAfterTransmit callback to turn PTT off
     */
    private void removeQueuedCandidate(String callsign) {
        CandidateQueue.removeCallsign(GeneralVariables.candidateCallSignList_CQME, callsign);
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

    private void finishFinal73(int sentOrder, String sentTarget, boolean sentFreeText, Ft8Message sent) {
        String currentTarget = toCallsign == null ? null : toCallsign.callsign;
        if (FinalMessageCompletion.shouldReturnToCq(sentOrder, sentTarget, sentFreeText,
                functionOrder, currentTarget)) {
            FinalMessageCompletion.Reply retry = selectedRetry;
            int attempts = retry == null ? 1 : retry.sent + 1;
            removeQueuedCandidate(sentTarget);
            resetToCQ();
            if (activated) lastFinal = new FinalMessageCompletion.Reply(sentTarget, sent.band,
                    sent.getSlotStartUtc(), slotDuration(sent.signalFormat == FT8Common.FT4_MODE), attempts);
            mutableFunctionOrder.postValue(functionOrder);
        }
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
            if (lastFinal != previous || GeneralVariables.forceOnce || !eligibleRetry(previous)
                    || GeneralVariables.checkIsExcludeCallsign(previous.station)
                    || GeneralVariables.isHiddenCallsign(previous.station)) return false;
            setTransmit(new TransmitCallsign(0, 0, previous.station, m.freq_hz, m.getSequence(), m.snr),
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
    private void doComplete() {
        if (toCallsign != null) removeQueuedCandidate(toCallsign.callsign);
        //messageEndTime = UtcTimer.getSystemTime();//get the end time
		
		
		if (saveQso) {
			LogExt.d(TAG, "QSO already saved, skip.");
			return;
		}
		saveQso = true;
		
		LogExt.d(TAG, "   doComplete() ✅ both reports exchanged, treating QSO as complete");
		GeneralVariables.qsoCnt++;
		databaseOpr.writeConfig("qsoCnt", String.valueOf(GeneralVariables.qsoCnt), null);
						
		//GeneralVariables.sendToSSE(TAG , "✅ Both sides exchanged reports, treat the QSO as complete" );

        //if the other station has no grid, look it up in the historical callsign-to-grid table
        toMaidenheadGrid = GeneralVariables.getGridByCallsign(toCallsign.callsign, databaseOpr);

        if (messageStartTime == 0) {//if there is no start time, use now
            messageStartTime = UtcTimer.getSystemTime();
        }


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


        messageEndTime = UtcTimer.getSystemTime();
		
        if (onTransmitSuccess != null) { // saves the QSO
            onTransmitSuccess.doAfterTransmit(new QSLRecord(
                    messageStartTime,
                    messageEndTime,
                    GeneralVariables.myCallsign,
                    GeneralVariables.getMyMaidenhead4Grid(),
                    toCallsign.callsign,
                    toMaidenheadGrid,
                    sentTargetReport != -100 ? sentTargetReport : sendReport,
                    receiveTargetReport != -100 ? receiveTargetReport : receivedReport,//if the report to the other station is not -100, use the recorded sent report
                    GeneralVariables.isFT4 ? "FT4" : "FT8",
                    GeneralVariables.band,
                    //Math.round(GeneralVariables.getBaseFrequency()
					Math.round(currentTxFrequency)).withTransmitRfHz(transmittedRfFor(toCallsign.callsign))
            );

            GeneralVariables.addQSLCallsign(toCallsign.callsign);//add the worked callsign to the list
			ToastMessage.show(String.format("[QSO] : %s , at %s", toCallsign.callsign
                    , BaseRigOperation.getFrequencyAllInfo(GeneralVariables.band)));
        }

    }

    /**
     * Set the order of the message to transmit now
     *
     * @param order order
     */
    public void setCurrentFunctionOrder(int order) {
        lastFinal = selectedRetry = null;
        functionOrder = order;
        for (int i = 0; i < functionList.size(); i++) {
            functionList.get(i).setCurrentOrder(order);
        }
        //    resetTargetReport();//reset signal reports
        //}
        //}
        mutableFunctions.postValue(functionList);
        prestageDigibrig();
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
					if (toCallsign.callsign.equalsIgnoreCase(GeneralVariables.targetCallsign))
						GeneralVariables.targetCallsignsnr = ft8Message.snr;
					
					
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

	void callFromCQME(String msg)
	{
		if(!GeneralVariables.candidateCallSignList_CQME.isEmpty() )
		{
			LogExt.d(TAG, "   After calling, before returning to CQ, picking from the list of stations that called me!!!");
			Map<String, Object> candidateInfo=GeneralVariables.getCandidateInfo_CQME(false);
			String toCallSignStr = (String) candidateInfo.get("callSign");
			int NextOrder = (int) candidateInfo.get("order");
			float freq = (float) candidateInfo.get("freq");
			int seq = (int) candidateInfo.get("seq");
			int snrInt = (int) candidateInfo.get("snr");
			String maidenGrid=(String) candidateInfo.get("maidengrid");
						
									
			//remove other entries with the same callsign
			GeneralVariables.delOneCandidateInfo_CQME(toCallSignStr);	
						
						
			NextOrder += 1;
			if(NextOrder>=6)
				NextOrder=1;
						
			functionOrder = NextOrder;
						
						
			LogExt.d(TAG , "Target: "+toCallSignStr+ " functionOrder:"+functionOrder );
						
			resetTargetReport();
			GeneralVariables.noReplyCount=0;
			generateFun();
			setCurrentFunctionOrder(functionOrder);//set the current message
			mutableToCallsign.postValue(toCallsign);
			
			setTransmit(new TransmitCallsign(0, 0, toCallSignStr,  freq
										, seq, snrInt), functionOrder, maidenGrid );	 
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

	/* Auto CQ (AUTOCQ) auto-reply mode
	   message parsing mode
	   message handling parse BV6LC
	*/
	public void parseMessages(ArrayList<Ft8Message> msgList) 
	{
		double score;
		int FunOrder;
		
		String snr;
		int snrInt=-100;
		
		String maidenGrid="";
		
		String myCallSign;
		String myGrid;
		String fromCallsign; // sender callsign getCallsignTo
		
		
		int respOrder=-1;
		
		
		// store the best callsign info
		Ft8Message bestMessage = null;
		double highestScore = 0;
		String bestTarget="";
		int bestFunOrder=0;
		String bestmaidenGrid="";
		float bestFreqHz=0.0f;
		int bestSnr=-100;
		
		int parserSeq=sequential;
		
		String DebugStr;

		Ft8Message msg; // holds each message
		String grid ;	// holds each message's grid
		
		
		DebugStr="";
		
		
		int loopCount = 0; // safeguard when excluding while searching the best CQ target
		int maxLoops = 10; // max number of attempts

		if ( GeneralVariables.myCallsign.length() < 3) 
			{
				LogExt.d(TAG, "   XXXX ====== myCallsign.length() < 3 ==== own callsign not set, skipping"  );
				return; // own callsign not set, nothing to do
			}

        // Older versions incorrectly queued POTA/SOTA CQs as direct replies.
        GeneralVariables.candidateCallSignList_CQME.removeIf(candidate -> {
            Object text = candidate.get("msgtext");
            return text instanceof String && ((String) text).trim().matches("(?i)^CQ(?:\\s.*)?$");
        });

		ArrayList<Ft8Message> messages = new ArrayList<>(msgList); // work on a copy to avoid concurrent modification
		// Callers who gave up, or were heard calling CQ or working someone else, are no longer waiting.
		CandidateQueue.dropExpired(GeneralVariables.candidateCallSignList_CQME, UtcTimer.getSystemTime());
		for (Ft8Message heard : messages) {
			CandidateQueue.dropMovedOn(GeneralVariables.candidateCallSignList_CQME,
					heard.getCallsignFrom(), heard.getCallsignTo(), GeneralVariables::checkIsMyCallsign);
		}
		// check the received messages first; decide what to do next based on the current progress
		if( (messages.size() > 0))
		{
			parserSeq=messages.get(0).getSequence(); // get the current sequence
		}
		
		//mutableSequential.postValue(sequential^1);//notify the transmit sequence changed
		//mutableSequential.postValue(sequential);//notify the transmit sequence changed

		
		LogExt.d(TAG , " ●●●●●●parseMessages() funOrd:"+functionOrder + " parserSeq:" + parserSeq+ " mySeq:"+sequential +" MsgSize:"+messages.size() + isTransmitting);
		if(toCallsign!=null)
		{
			DebugStr=" ●● To:" + toCallsign.callsign ;
		}	
		
		
		// find the best callsign
		if ( (messages.size() > 0) && parserSeq!=sequential) // only when there are messages from the other slot, to avoid slowdowns and excess output
		{	
			respOrder = checkFunctionOrdFromMessages(messages);//number of the other station's reply in the messages, -1 if none
			DebugStr=DebugStr+ " Resp:"+ respOrder;
			
			loopCount = 0;
			
			DebugStr="   ====== best-callsign search: loop start" + DebugStr ;
			
			LogExt.d(TAG, DebugStr );
			DebugStr="";
			
			myCallSign=GeneralVariables.myCallsign;
			myGrid=GeneralVariables.getMyGrid();
			
			long best_freq_hz=0;
			
			
			// from the received messages, find the best CQ target and stations calling me
			while(true)
			{	
				// check all received messages in turn
				highestScore=0;
				
				for (int i = messages.size() - 1; i >= 0; i--) 
				{
					score=0;
					FunOrder=-1;
					
					msg = messages.get(i);
					// get the callsign and other info
					
					fromCallsign = msg.getCallsignFrom(); 				// sender callsign getCallsignTo
					grid = msg.getMaidenheadGrid(databaseOpr);
					parserSeq=msg.getSequence();						// get the current sequence
					
					// 🔁 follow frequency: if the station is the current QSO partner, follow even if it is calling CQ
					if (
						followsStation(toCallsign)
						&& fromCallsign.equals(toCallsign.callsign)
						&& msg.freq_hz > 0
					) {
						if (Math.abs(currentTxFrequency - msg.freq_hz) > 1) {
							useTxFrequency(msg.freq_hz);
							toCallsign.frequency= msg.freq_hz;
							prestageDigibrig();
							LogExt.d(TAG, "🎯 Follow frequency update (decode) → " + currentTxFrequency + " Hz");
						}
					}

					FunOrder = QsoSequencer.heardOrder(msg);
					snr = msg.getdB().replaceAll("[^\\d-]", "").trim(); // keep only the digits of the SNR
					snrInt = Integer.parseInt(snr);
					maidenGrid = msg.getmaidenGrid();

					if (QsoSequencer.ignores(msg, toCallsign == null ? null : toCallsign.callsign)) {
						LogExt.d(TAG, "Not scoring " + fromCallsign);
						continue;
					}
					// A directed CQ (CQ DX, CQ EU, CQ JA, CQ 28) that does not include us.
					if (msg.checkIsCQ() && !CqDirected.mayAnswer(msg.callsignTo,
							placeOf(myCallSign), placeOf(fromCallsign), this::placeOf)) {
						LogExt.d(TAG, "Not for us: " + msg.callsignTo + " " + fromCallsign);
						continue;
					}

					// Queue anyone calling us, and forgive them an earlier failed attempt.
					if (QsoSequencer.callsMe(msg, myCallSign)) {
						GeneralVariables.addOneCandidateInfo(msg.getCallsignFrom(), FunOrder, msg.freq_hz, msg.getSequence(), snrInt, maidenGrid, msg.getMessageText());
						GeneralVariables.failCallSignList.remove(msg.getCallsignFrom());
					}

					// A followed station's closing message must not bypass the final-reply limit.
					if (FunOrder == 4 && "RR73".equalsIgnoreCase(msg.extraInfo.trim())
							&& GeneralVariables.checkIsMyCallsign(msg.getCallsignTo())) continue;
					score = sequencer.score(msg, FunOrder, snrInt, grid, myGrid, myCallSign);
					if (GeneralVariables.autoFollowCQ && score > 0 && score > highestScore) {
						highestScore = score;
						bestTarget = fromCallsign;
						bestMessage = msg;
						bestmaidenGrid = maidenGrid;
						bestFreqHz = msg.freq_hz;
						bestSnr = snrInt;
						bestFunOrder = QsoSequencer.orderWithUs(msg, FunOrder);
					}
					LogExt.d(TAG, "Score " + fromCallsign + " step " + FunOrder + ": " + score);
				}
			
				// Stop once a best station is found or nothing is left to forgive. Without auto-follow
				// no station is ever picked, so forgiving would just empty the fail list each decode.
				if (bestMessage != null || GeneralVariables.failCallSignList.isEmpty()
						|| !GeneralVariables.autoFollowCQ) {
					break;
				}
					
				// if no valid message is found, remove the first FailCallSign element and recompute
				if ( (bestMessage == null) && (!GeneralVariables.failCallSignList.isEmpty()) ) {
					GeneralVariables.failCallSignList.remove(0);
					LogExt.d(TAG,"  No best callsign, removing the first entry from the ignore list");
				}	
				
				loopCount++;
				if (loopCount > maxLoops) { 
					LogExt.e(TAG, "Max loop count exceeded, breaking out to avoid an infinite loop");
					break;
				}
			}
			
			LogExt.d(TAG,"   ====== best-callsign search: loop end===Best Target:[ "+bestTarget + " ] Score: ["+highestScore +" ] Ord:"+bestFunOrder);		
			
			String candidates = GeneralVariables.candidateCallSignList_CQME.stream()
								.map(m -> String.valueOf(m.get("callSign"))) // replace with your actual key
								.collect(Collectors.joining(", "));
			LogExt.d(TAG, "   1:candidates that have called me: " + candidates );
			
			GeneralVariables.SendtoSSE_field("callmelist", "");  // clear the CallMe list
			for (Map<String, Object> m : GeneralVariables.candidateCallSignList_CQME) 
			{
				String TmpMsgText = String.valueOf(m.get("msgtext"));
				GeneralVariables.SendtoSSE_field("callmelist", TmpMsgText);  // send one at a time
				//LogExt.d(TAG, "📡 Called me: " + callSign);
			}
			
			GeneralVariables.SendtoSSE_field("ignorelist", "");  // clear the ignore list
			for (String TmpcallSign : GeneralVariables.failCallSignList) {
				GeneralVariables.SendtoSSE_field("ignorelist", TmpcallSign);  // send one at a time
			}
			
			candidates = String.join(",", GeneralVariables.failCallSignList);
			LogExt.d(TAG, "   3:-current ignore list: " + candidates );
			
		}	
		if( parserSeq==sequential) // ------------I am transmitting
		{
			LogExt.d(TAG, "    Same TX period, already checked for CQ completion (RR73/73), skipping the rest!!!");
			return;
		}
		
		
		// An empty decode is not a missed reply (the radio or band may be quiet). The old
		// "back to CQ after 73" branch here never ran: an empty list counts as our own slot above.
		if (messages.isEmpty()) return;
		
		if( GeneralVariables.forceOnce )
		{    //Force Once requested
			GeneralVariables.forceOnce=false;
			LogExt.d(TAG, "====== user selection, ignoring received order!!===="  );
			return;
		}	
		
		
        // A duplicate decode cannot schedule another response. Discard a retry that missed its slot.
        if (selectedRetry != null) {
            if (eligibleRetry(selectedRetry)) return;
            resetToCQ();
        }
        if (retryFinal73(messages)) return;
        lastFinal = null;

		// Decide the next step now that the decode has been read.
		if (toCallsign != null)
		{
			if (respOrder == -1)
			{
				if (!"CQ".equalsIgnoreCase(toCallsign.callsign))
				{
					GeneralVariables.noReplyCount += 1;
					LogExt.d(TAG, "functionOrder:" + functionOrder + " no reply count " + GeneralVariables.noReplyCount);
				}
				GeneralVariables.SendtoSSE_field("cqcnt", String.valueOf(GeneralVariables.noReplyCount));
				GeneralVariables.SendtoSSE_field("maxretry", String.valueOf(GeneralVariables.noReplyLimit));

				// Out of retries: fail the target and fall back to CQ, then look for someone else below.
				if (QsoSequencer.givesUp(GeneralVariables.noReplyCount, GeneralVariables.noReplyLimit))
				{
					LogExt.d(TAG, "No reply limit reached at functionOrder " + functionOrder);
					if (!"CQ".equalsIgnoreCase(toCallsign.callsign)
							&& !GeneralVariables.failCallSignList.contains(toCallsign.callsign))
					{
						GeneralVariables.failCallSignList.add(toCallsign.callsign);
					}
					LogExt.d(TAG, "Fail list: " + String.join(", ", GeneralVariables.failCallSignList));
					GeneralVariables.delOneCandidateInfo_CQME(toCallsign.callsign);
					GeneralVariables.noReplyCount = 0;
					toCallsign.callsign = "CQ";
					resetTargetReport();
				}
			}
			GeneralVariables.SendtoSSE_field("cqcnt", String.valueOf(GeneralVariables.noReplyCount));

			QsoSequencer.Step step;
			if ("CQ".equalsIgnoreCase(toCallsign.callsign) || toCallsign.callsign.isEmpty())
			{
				step = QsoSequencer.whileCallingCq(bestMessage != null, bestFunOrder,
						GeneralVariables.candidateCallSignList_CQME.isEmpty());
			}
			else if (respOrder != -1)
			{
				functionOrder = respOrder + 1;
				if (QsoSequencer.logsQso(respOrder, saveQso)) doComplete();
				step = QsoSequencer.afterReply(respOrder, GeneralVariables.candidateCallSignList_CQME.isEmpty());
			}
			else
			{
				step = QsoSequencer.withoutReply(functionOrder, GeneralVariables.candidateCallSignList_CQME.isEmpty());
			}
			LogExt.d(TAG, "Sequencer step " + step + " target " + toCallsign.callsign + " best " + bestTarget);

			switch (step)
			{
				case CALL_QUEUED:
					callFromCQME("");
					return;
				case CALL_BEST:
					toCallsign.callsign = bestMessage.getCallsignFrom();
					functionOrder = QsoSequencer.callOrder(bestFunOrder);
					resetTargetReport();
					generateFun();
					setCurrentFunctionOrder(functionOrder);
					mutableFunctionOrder.postValue(functionOrder);
					mutableToCallsign.postValue(toCallsign);
					setTransmit(new TransmitCallsign(0, 0, toCallsign.callsign, bestFreqHz
							, parserSeq, bestSnr), functionOrder, bestmaidenGrid);
					return;
				case ADVANCE:
					setCurrentFunctionOrder(functionOrder);
					mutableFunctionOrder.postValue(functionOrder);
					GeneralVariables.noReplyCount = 0;
					return;
				case KEEP_CALLING:
					generateFun();
					setCurrentFunctionOrder(functionOrder);
					mutableToCallsign.postValue(toCallsign);
					mutableFunctionOrder.postValue(functionOrder);
					return;
				case RETURN_TO_CQ:
					resetToCQ();
					resetTargetReport();
					setCurrentFunctionOrder(functionOrder);
					mutableToCallsign.postValue(toCallsign);
					mutableFunctionOrder.postValue(functionOrder);
					return;
			}
		}
		else
		{
			LogExt.d(TAG, "No target set");
			resetToCQ();
		}
	}
	// Parser end -----------------------------------------------------------------------------------------------------------
	// Parser end -----------------------------------------------------------------------------------------------------------
	// Parser end -----------------------------------------------------------------------------------------------------------
		

    public boolean isSynFrequency() {
        return GeneralVariables.synFrequency;
    }


    public boolean isActivated() {
        return activated;
    }

    public void setActivated(boolean activated) {
        if (activated && GeneralVariables.phoneMode) return;
        if (activated && !this.activated) GeneralVariables.resetLaunchSupervision();
        this.activated = activated;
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

    /**
     * Reset the transmit sequence to 6; the slot also changes
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    public void restTransmittingAndChangeSeq() {
        if (GeneralVariables.myCallsign.length() < 3) {
            return;
        }
        //my callsign type must be checked to determine i3n3 !!!
        int i3 = GenerateFT8.checkI3ByCallsign(GeneralVariables.myCallsign);
		
		
		sequential=(UtcTimer.getNowSequential()+1) % 2;
		
		
		LogExt.d(TAG, "Seq:" + sequential );
		
        setTransmit(new TransmitCallsign(i3, 0, "CQ", sequential)
                , 6, "");
				

        // No immediate doTransmit here: sequential now names the next slot, so the timer
        // starts CQ there.
    }

    /**
     * Reset the report for the other station to -100;
     */
    public void resetTargetReport() {
        lastFinal = selectedRetry = null;
        receiveTargetReport = -100;
        sentTargetReport = -100;
		send73=false;
		lastTransmitFrequency = null;
		saveQso=false;
    }

    /**
     * Reset the transmit sequence to step 6 (CQ); does not change the slot.
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    /** Choose the transmit slot by hand. A slot picked by hand means calling CQ in it. */
    public void selectSlot(int slot) {
        sequential = slot & 1;
        mutableSequential.postValue(sequential);
        resetToCQ();
    }

    public void resetToCQ() {

        resetTargetReport();
		
        if (toCallsign == null) {
			if(GeneralVariables.myCallsign.length()>0){
				//my callsign type must be checked to determine i3n3 !!!
				int i3 = GenerateFT8.checkI3ByCallsign(GeneralVariables.myCallsign);
				//setTransmit(new TransmitCallsign(i3, 0, "CQ", (UtcTimer.getNowSequential() + 1) % 2)
				setTransmit(new TransmitCallsign(i3, 0, "CQ", sequential )
						, 6, "");

			}
			else{
				ToastMessage.show("CallSign Empty");
			}
        } else {
            functionOrder = 6;
            toCallsign.callsign = "CQ";
            //mutableToCallsign.postValue(toCallsign);//set the call target
            
			
			// ⭐⭐ force-reset the CQ transmit frequency ⭐⭐
			updateTxFrequencyForCurrentState();
			mutableToCallsign.postValue(toCallsign);
			
			generateFun();
			
        }
    }
	
	
	/**
     * Call the given callsign
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    public void callToCallSign(String callSign, int otherSequential, boolean nextseq,int snr,float otherFreqHz) {
		if (GeneralVariables.myCallsign == null || GeneralVariables.myCallsign.isEmpty()) {
			ToastMessage.show("My callsign is empty");
			return;
		}
		
		resetTargetReport();
		GeneralVariables.targetCallsign = callSign;
		GeneralVariables.targetCallsignsnr = snr;
		functionOrder = 1;
		GeneralVariables.noReplyCount = 0;
		
		
		// choose the slot (useOppositeSeq decides whether to use the opposite of the other station)
		int seq = nextseq  ? (otherSequential + 1) % 2 : sequential;
		
		sequential=seq;
		
		
		// With TX=RX on, reply on the other station's frequency, including the first call.
		float txFreq = GeneralVariables.synFrequency && otherFreqHz > 0
				? otherFreqHz : GeneralVariables.getBaseFrequency();
		toCallsign = new TransmitCallsign(GenerateFT8.checkI3ByCallsign(GeneralVariables.myCallsign),
				0, callSign, txFreq, seq, snr);
		mutableToCallsign.postValue(toCallsign);
		mutableSequential.postValue(sequential);
		
		
		//check whether the audio frequency needs to change
		updateTxFrequencyForCurrentState();
		
		// build the transmit content
		generateFun();
		setCurrentFunctionOrder(functionOrder);
		setTransmit(toCallsign, functionOrder, "");
    }
	
	public boolean isCallingCQ()
	{
		if(toCallsign==null)
		{
			return true;
		}
		else if("CQ".equals(toCallsign.callsign))
			{
				return true;
			}
		return false;	
	}


    public boolean isTransmitFreeText() {
        return transmitFreeText;
    }

    public void setFreeText(String freeText) {
        this.freeText = freeText;
        prestageDigibrig();
    }

    private void cancelFinalRetry() {
        lastFinal = null;
        if (selectedRetry != null) {
            resetToCQ();
            mutableFunctionOrder.postValue(functionOrder);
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
            //todo may need changing: keep a list recording each callsign, grid, time and band
            if (transmitSignal.functionOrder == 1 || transmitSignal.functionOrder == 2) {//message 1 or 2 means the QSO has started
                transmitSignal.messageStartTime = UtcTimer.getSystemTime();
            }
            if (transmitSignal.messageStartTime == 0) {//if there is no start time, use now
                transmitSignal.messageStartTime = UtcTimer.getSystemTime();
            }

            //used to show the message about to be transmitted
            Ft8Message msg;
            if (transmitSignal.transmitFreeText) {
                msg = new Ft8Message("CQ", GeneralVariables.myCallsign, transmitSignal.freeText);
                msg.i3 = 0;
                msg.n3 = 0;
            } else {
                msg = transmitSignal.getFunctionCommand(transmitSignal.functionOrder);
				
            }
			
			transmitSignal.currentMessage = msg; // save the current transmit message
			
            msg.modifier = GeneralVariables.toModifier;
			msg.freq_hz = currentTxFrequency;
			
			
			msg.band = GeneralVariables.band;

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
            float localTxTone = currentTxFrequency;
            radio.yl3ask.ft8yl.radio.RadioController.Plan localPlan = null;
            if (GeneralVariables.connectMode != ConnectMode.DIGIBRIG && transmitSignal.onDoTransmitted != null) {
                try {
                    localPlan = transmitSignal.onDoTransmitted.onPrepareLocalTransmit(msg.band, localTxTone);
                    if (localPlan != null) localTxTone = localPlan.audioHz;
                    if (!activated || Thread.currentThread().isInterrupted()) return;
                    transmitSignal.onDoTransmitted.onBeforeTransmit(msg, transmitSignal.functionOrder);
                } catch (KeySkipped skipped) {
                    Log.i(TAG, "Skipped local TX: " + skipped.getMessage());
                    try { transmitSignal.onDoTransmitted.onAfterTransmit(msg, transmitSignal.functionOrder); }
                    catch (RuntimeException releaseError) { Log.w(TAG, "Release after a skipped key failed", releaseError); }
                    return;
                } catch (java.io.IOException | RuntimeException error) {
                    Log.e(TAG, "Could not key the radio", error);
                    try { transmitSignal.onDoTransmitted.onAfterTransmit(msg, transmitSignal.functionOrder); }
                    catch (RuntimeException releaseError) { error.addSuppressed(releaseError); }
                    transmitSignal.setActivated(false);
                    ToastMessage.show("Could not key the radio: " + error.getMessage());
                    return;
                }
            }
			//ToastMessage.show(String.format("Send %s",transmitSignal.functionOrder)); BV6LC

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
                    onDoTransmitted.onAfterTransmit(msg, transmitSignal.functionOrder);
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
					
					
            FinalMessageCompletion.Reply retry = selectedRetry;
            int attempt = retry == null ? GeneralVariables.noReplyCount + 1 : retry.sent + 1;
			LogExt.d(TAG ,  " TX start Ord:"+transmitSignal.functionOrder+String.format(" TX:(%.0fHz) %s Cnt=%d/%d"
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
                transmitSignal.playFT8Signal(msg, localTxTone, localPlan);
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

		prestageDigibrig();
		LogExt.d(TAG, "🎯 updateTxFrequency → " + currentTxFrequency + " Hz");
		
	}
	private static boolean isCQ(String callsign) {
		return callsign == null || callsign.isEmpty() || "CQ".equalsIgnoreCase(callsign);
	}

}
