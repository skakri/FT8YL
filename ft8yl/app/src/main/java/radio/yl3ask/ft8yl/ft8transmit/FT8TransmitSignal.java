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

import android.annotation.SuppressLint;

import radio.yl3ask.ft8yl.LogExt;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.log.QSLRecord;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.OnUtcTimer;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.util.ArrayList;
import java.util.Map;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import java.util.List;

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

	private void useTxFrequency(float hz) {
		currentTxFrequency = hz;
		mutableTxFrequencyWriter.postValue(hz);
	}

    private volatile boolean isTransmitting = false;
    private volatile int transmitPercent = -1;

    /** Audio sent or played for this transmission, when the output reports it. */
    public int getTransmitPercent() { return transmitPercent; }
    private final Object txLock = new Object();
    private Thread txThread;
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

    /** Stop and replacement invalidate callbacks and completions from earlier attempts. */
    private final java.util.concurrent.atomic.AtomicInteger playbackId = new java.util.concurrent.atomic.AtomicInteger();

    public UtcTimer transmitSlotTimer;
	private int timerSlotLen;

    /** Replaced whole, never added to or cleared: the UI reads it while the transmitter rebuilds it. */
    public volatile List<FunctionOfTransmit> functionList = new ArrayList<>();
    private final MutableLiveData<List<FunctionOfTransmit>> mutableFunctionsWriter = new MutableLiveData<>();
    public final LiveData<List<FunctionOfTransmit>> mutableFunctions = mutableFunctionsWriter;
	
	
	private final QsoSequencer sequencer = new QsoSequencer();

    private volatile FinalMessageCompletion.Reply lastFinal;
    private volatile FinalMessageCompletion.Reply selectedRetry;

    private final TransmitLink link;
    private final ExecutorService doTransmitThreadPool = Executors.newFixedThreadPool(2);

    private final RadioState session = RadioState.current();

    public void setVolume(float level) {
        link.setVolume(level);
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
        link = new TransmitLink(doTransmitted);
        this.onTransmitSuccess = onTransmitSuccess;//event for saving the QSL
        this.databaseOpr = databaseOpr;

        setTransmitting(false);
        setActivated(false);

        GeneralVariables.mutablePower.observeForever(powerObserver);
        // Start on CQ with its message built, so it can be shown before any call is made.
        synchronized (qsoLock) { resetCqLocked(); }

        restartTimer(); // create a 7.5 s or 15 s timer depending on isFT4
    }
	

    /**
     * Transmit immediately
     */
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
        if (!link.validatesTransmitRf()
                && BaseRigOperation.checkIsWSPR2(
                state.band + Math.round(GeneralVariables.getBaseFrequency()))) {
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.use_wspr2_error)
                    , BaseRigOperation.getFrequencyAllInfo(state.band)));
            setActivated(false);
            return;
        }
        
		
        doTransmitThreadPool.execute(() -> runSlot(state));
		
        mutableFunctionsWriter.postValue(functionList);
    }

    public void replyTo(Ft8Message msg) {
        synchronized (qsoLock) {
            selectLocked(msg.getFromCallTransmitCallsign(), -1, msg.extraInfo);
            if (matchesExchange(msg) && GeneralVariables.checkIsMyCallsign(msg.getCallsignTo())) exchange.heard(msg.extraInfo);
        }
        prestage();
    }

    public void setTransmit(TransmitCallsign target, int order, String grid) {
        if (target == null) return;
        synchronized (qsoLock) {
            selectLocked(target, order, grid);
        }
        prestage();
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
        prestage();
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
        int order = functionOrder;
        ArrayList<FunctionOfTransmit> functions = new ArrayList<>();
        // A CQ (6) is a single message; a QSO shows the whole sequence.
        for (int i = order == 6 ? 6 : 1; i <= 6; i++) {
            FunctionOfTransmit function = new FunctionOfTransmit(i, getFunctionCommand(i), false);
            function.setCurrentOrder(order);
            functions.add(function);
        }
        functionList = functions;
        mutableFunctionsWriter.postValue(functions);
        //setCurrentFunctionOrder(functionOrder);//set the current message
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
        prestage();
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
                ToastMessage.show(String.format("Logged QSO with %s on %s", station,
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
        prestage();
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
        prestage();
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
        if (activated) prestage();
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
        synchronized (txLock) {
            return isTransmitting || txThread != null;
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
        synchronized (txLock) {
            if (!transmitting) playbackId.incrementAndGet();
            isTransmitting = transmitting;
            if (!transmitting && txThread != null && txThread != Thread.currentThread()) {
                txThread.interrupt();
                cancelledTxThread = txThread;
            }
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
        prestage();
    }

    public void resetToCQ() {
        synchronized (qsoLock) { resetCqLocked(); }
        prestage();
    }

    public void selectCQ() {
        synchronized (qsoLock) {
            resetCqLocked();
            forceOnce = true;
        }
        prestage();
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
        prestage();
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
        prestage();
    }

    public void resumeCalling() {
        if (preferences().myCallsign.length() < 3) return;
        synchronized (qsoLock) {
            if (toCallsign == null || isCQ(toCallsign.callsign)) return;
            boolean forced = forceOnce;
            callLocked(toCallsign.callsign, toCallsign.snr, GeneralVariables.getBaseFrequency());
            forceOnce = forced;
        }
        prestage();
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
        prestage();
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
        prestage();
        if (transmitFreeText) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.trans_free_text_mode));
        } else {
            ToastMessage.show((GeneralVariables.getStringFromResource(R.string.trans_standard_messge_mode)));
        }
    }

    private Ft8Message prepareMessage(RadioState state, Settings settings) {
        Ft8Message msg;
        if (transmitFreeText) {
            msg = new Ft8Message("CQ", settings.myCallsign, freeText);
            msg.i3 = msg.n3 = 0;
        } else {
            msg = getFunctionCommand(functionOrder, settings);
        }
        msg.modifier = settings.toModifier;
        msg.freq_hz = currentTxFrequency;
        msg.band = state.band;
        msg.signalFormat = state.isFT4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE;
        msg.transmitState = state;
        return msg;
    }

    /** Serialize playback through release, allowing a mid-slot replacement to wait for Stop. */
    TransmitLink.Outcome runSlot(RadioState state) {
        int playback;
        synchronized (txLock) {
            long deadline = android.os.SystemClock.elapsedRealtime() + 1000;
            boolean waited = false;
            while (txThread != null && txThread == cancelledTxThread) {
                long remaining = deadline - android.os.SystemClock.elapsedRealtime();
                if (remaining <= 0) return TransmitLink.Outcome.MISSED;
                waited = true;
                try { txLock.wait(remaining); }
                catch (InterruptedException stopped) { return TransmitLink.Outcome.CANCELLED; }
            }
            if (!state.isCurrent() || !activated || txThread != null) return TransmitLink.Outcome.CANCELLED;
            if (waited) {
                long now = UtcTimer.getSystemTime();
                if (UtcTimer.sequential(now, state.isFT4) != sequential
                        || now % slotMs(state.isFT4) >= latestStartMs(state.isFT4))
                    return TransmitLink.Outcome.MISSED;
            }
            txThread = Thread.currentThread();
            playback = playbackId.incrementAndGet();
        }
        try {
            return sendSlot(state, playback);
        } finally {
            synchronized (txLock) {
                isTransmitting = false;
                mutableIsTransmittingWriter.postValue(false);
                txThread = null;
                cancelledTxThread = null;
                txLock.notifyAll();
            }
            Thread.interrupted();
            prestage();
        }
    }

    private TransmitLink.Outcome sendSlot(RadioState state, int playback) {
        Settings settings = preferences();
        Ft8Message msg;
        int order, attempt;
        boolean free;
        long revision;
        synchronized (qsoLock) {
            if (!state.isCurrent() || playback != playbackId.get()) return TransmitLink.Outcome.CANCELLED;
            revision = selection;
            order = functionOrder;
            free = transmitFreeText;
            attempt = selectedRetry == null ? noReplyCount + 1 : selectedRetry.sent + 1;
            if (order == 1 || order == 2 || messageStartTime == 0) messageStartTime = UtcTimer.getSystemTime();
            currentMessage = msg = prepareMessage(state, settings);
        }
        TransmitLink.Result result = link.send(new TransmitLink.Job(msg, settings, order), new TransmitLink.Events() {
            @Override public boolean current() {
                return activated && state.isCurrent() && playbackId.get() == playback
                        && !Thread.currentThread().isInterrupted();
            }

            @Override public boolean started() {
                synchronized (txLock) {
                    if (!current()) return false;
                    transmitPercent = -1;
                    isTransmitting = true;
                    mutableIsTransmittingWriter.postValue(true);
                }
                mutableTransmittingMessageWriter.postValue(String.format(" (%.0fHz) %s", msg.freq_hz, msg.getMessageText()));
                LogExt.d(TAG, "TX start order " + order + " " + msg.getMessageText()
                        + " attempt " + attempt + "/" + settings.noReplyLimit);
                GeneralVariables.SendtoSSE_field("cq", msg.getMessageText());
                GeneralVariables.SendtoSSE_field("maxretry", String.valueOf(settings.noReplyLimit));
                return true;
            }

            @Override public void progress(int percent) {
                if (current()) transmitPercent = percent;
            }
        });
        if (result.outcome == TransmitLink.Outcome.SENT) {
            sentSuccessfully(msg, order, free, revision, settings, playback, result.rfHz);
        } else if (result.stopReason != null && playback == playbackId.get() && state.isCurrent()) {
            setActivated(false);
            ToastMessage.show(result.stopReason);
        }
        return result.outcome;
    }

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
		return TransmitLink.latestStartMs(preferences(), ft4);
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

    public void prestage() {
        Settings settings = preferences();
        RadioState state = RadioState.current();
        if (!session.sameSession(state) || state.phoneMode || state.band <= 0 || !activated
                || isTransmitAudioActive() || !link.needsPrestage(settings)) return;
        Ft8Message message;
        synchronized (qsoLock) {
            message = prepareMessage(state, settings);
        }
        link.prestage(message);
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
