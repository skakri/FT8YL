package radio.yl3ask.ft8yl.ft8transmit;

import radio.yl3ask.ft8yl.RadioState;
import radio.yl3ask.ft8yl.SessionStatus;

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

import android.os.SystemClock;
import android.annotation.SuppressLint;

import radio.yl3ask.ft8yl.LogExt;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.OperatorWatchdog;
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
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import java.util.List;

public class FT8TransmitSignal {
    private static final String TAG = "FT8TransmitSignal";

    /** How far into our slot a decode may still change the message; audio must start by 1.5 s. */
    private static final long DECODE_WAIT_MS = 800;

    private boolean transmitFreeText = false;
    private String freeText = "FREE TEXT";

	private volatile Ft8Message currentMessage; //current message
	
    private final DatabaseOpr databaseOpr;
    private final Object qsoLock = new Object();
    /** Everything known about the stations on this band and mode; guarded by qsoLock. */
    private final QsoBook book = new QsoBook();
    /** What goes out in our next slot, as the book sees it now. Decided again when the slot starts. */
    private volatile QsoBook.Pick pick = book.choose(this::blocked, 0);
    /** The band and mode the book was filled on. */
    private long bookBand;
    private boolean bookFt4;
    /** The start of the slot being decoded, or -1. */
    private long decodingSlot = -1;

    public int noReplyCount() {
        synchronized (qsoLock) { return book.noReplyCount(); }
    }

    int waitingCount() {
        synchronized (qsoLock) { return book.waiting(this::blocked, UtcTimer.getSystemTime()).size(); }
    }

    boolean hasFailed(String station) {
        synchronized (qsoLock) { return book.hasGivenUp(station); }
    }

    /** Not answered or called by itself: an excluded prefix, or hidden with a swipe. */
    private boolean blocked(String station) {
        return GeneralVariables.checkIsExcludeCallsign(station)
                || GeneralVariables.isHiddenCallsign(station, preferences().qsoFilterOpt);
    }

    public void hideCallsign(String station) {
        synchronized (qsoLock) {
            GeneralVariables.hideCallsign(station);
            book.hide(station);
            chooseLocked(false);
        }
        prestage();
    }

    private final MutableLiveData<TransmitCallsign> mutableToCallsignWriter = new MutableLiveData<>();

    public final LiveData<TransmitCallsign> mutableToCallsign = mutableToCallsignWriter;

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

	private boolean followsStation(QsoStation target, Settings slotSettings) {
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

    private final OnTransmitSuccess onTransmitSuccess;//usually used to save QSL data

    /** Stop and replacement invalidate callbacks and completions from earlier attempts. */
    private final java.util.concurrent.atomic.AtomicInteger playbackId = new java.util.concurrent.atomic.AtomicInteger();

    public UtcTimer transmitSlotTimer;
	private int timerSlotLen;

    /** Replaced whole, never added to or cleared: the UI reads it while the transmitter rebuilds it. */
    public volatile List<FunctionOfTransmit> functionList = new ArrayList<>();
    private final MutableLiveData<List<FunctionOfTransmit>> mutableFunctionsWriter = new MutableLiveData<>();
    public final LiveData<List<FunctionOfTransmit>> mutableFunctions = mutableFunctionsWriter;
	
	
	private final CqScore cqScore = new CqScore();

    private final TransmitLink link;
    private final ExecutorService doTransmitThreadPool = Executors.newFixedThreadPool(2);

    private final RadioState session = RadioState.current();

    /** How long this session may go on transmitting without the operator. */
    public final OperatorWatchdog watchdog = new OperatorWatchdog(
            android.os.SystemClock::elapsedRealtime, () -> preferences().launchSupervision);
    private final ScheduledExecutorService watchdogTimer =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "operator-watchdog");
                thread.setDaemon(true);
                return thread;
            });
    private boolean watching; // guarded by qsoLock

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
        synchronized (qsoLock) {
            useChannelLocked();
            chooseLocked(true);
        }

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
                , pick.callsign()));
		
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
		
		if (!isActivated()) {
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
        //check for blacklisted frequencies (WSPR-2); frequency = rig frequency + audio frequency
        if (!link.validatesTransmitRf()
                && BaseRigOperation.checkIsWSPR2(
                state.band + Math.round(GeneralVariables.getBaseFrequency()))) {
            ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.use_wspr2_error)
                    , BaseRigOperation.getFrequencyAllInfo(state.band)));
            stopFor(SessionStatus.Stop.ERROR, "This frequency is reserved for WSPR-2");
            return;
        }
        
		
        doTransmitThreadPool.execute(() -> runSlot(state));
		
        mutableFunctionsWriter.postValue(functionList);
    }

    /** Answer a message the operator picked, in the slot opposite to it. */
    public void replyTo(Ft8Message msg) {
        List<Runnable> completed = new ArrayList<>();
        synchronized (qsoLock) {
            useChannelLocked();
            useSlotLocked(1 - msg.getSequence());
            Heard heard = Heard.of(msg, preferences().myCallsign);
            QsoStation known = heard == null ? null : book.find(heard.from);
            // An old row: the book has newer news of this contact.
            if (heard != null && heard.kind == Heard.Kind.US && (known == null || known.heardStep == 0))
                hearLocked(java.util.Collections.singletonList(heard), false, preferences(), completed);
            callLocked(msg.getCallsignFrom(), msg.snr, msg.freq_hz);
        }
        completed.forEach(Runnable::run);
        prestage();
    }

    /** Take in what stations say while transmit is off. */
    public void remember(List<Ft8Message> messages) {
        List<Runnable> completed = new ArrayList<>();
        lookUpCallers(messages);
        synchronized (qsoLock) {
            useChannelLocked();
            hearLocked(onChannelLocked(messages, preferences().myCallsign), false, preferences(), completed);
            if (operatorChooses(preferences())) chooseLocked(false); // callers come and go
        }
        completed.forEach(Runnable::run);
    }

    private List<Heard> onChannelLocked(List<Ft8Message> messages, String me) {
        List<Heard> decode = new ArrayList<>();
        for (Ft8Message msg : messages) {
            if (msg.band != bookBand || (msg.signalFormat == FT8Common.FT4_MODE) != bookFt4) continue;
            Heard heard = Heard.of(msg, me);
            if (heard != null) decode.add(heard);
        }
        return decode;
    }

    private void hearLocked(List<Heard> decode, boolean ourTurnNext, Settings settings, List<Runnable> completed) {
        book.stopAfterContact = stops(settings);
        book.contest = settings.contestMode;
        for (QsoStation station : book.heard(decode, ourTurnNext, settings.noReplyLimit, UtcTimer.getSystemTime()))
            completed.add(logLocked(station, settings));
    }

    /** After a band or mode change nobody in the book can hear us: start again from CQ. */
    private boolean useChannelLocked() {
        RadioState state = RadioState.current();
        if (state.band == bookBand && state.isFT4 == bookFt4) return false;
        bookBand = state.band;
        bookFt4 = state.isFT4;
        book.clear();
        chooseLocked(true);
        return true;
    }

    /** The radio changed band or mode. */
    public void followRadio() {
        synchronized (qsoLock) { useChannelLocked(); }
        prestage();
    }

    // Contest mode has its own rules and leaves the everyday settings as they are.
    private static boolean hunts(Settings settings) { return settings.autoFollowCQ && !settings.contestMode; }
    private static boolean stops(Settings settings) { return settings.stopAfterContact || settings.contestMode; }
    private static boolean operatorChooses(Settings settings) { return !settings.callFirst || settings.contestMode; }

    /** Decide what goes out next, and show it if it changed or the operator asked for it. */
    private void chooseLocked(boolean show) {
        Settings settings = preferences();
        book.listenOnly = hunts(settings) && !settings.huntCallsCq;
        book.operatorChooses = operatorChooses(settings);
        book.contest = settings.contestMode;
        QsoBook.Pick next = book.choose(this::blocked, UtcTimer.getSystemTime());
        boolean changed = next.station != pick.station || next.step != pick.step || next.idle != pick.idle
                || next.choosing != pick.choosing;
        pick = next;
        showCallersLocked();
        // The operator's tone holds until another station is worked; one repeat does not count.
        if (toneSetFor != null && !next.repeat && !toneSetFor.equals(next.callsign())) toneSetFor = null;
        updateTxFrequencyForCurrentState();
        if (!show && !changed) return;
        mutableToCallsignWriter.postValue(shownStation(next));
        mutableSequentialWriter.postValue(sequential);
        generateFun();
        mutableFunctionOrderWriter.postValue(next.step);
    }

    private TransmitCallsign shownStation(QsoBook.Pick shown) {
        String me = preferences().myCallsign;
        int i3 = me == null || me.length() < 3 ? 1 : GenerateFT8.checkI3ByCallsign(me);
        QsoStation station = shown.station;
        return station == null ? new TransmitCallsign(i3, 0, "CQ", sequential)
                : new TransmitCallsign(i3, 0, station.callsign, station.frequency, station.sequence, station.reportToSend());
    }

    @SuppressLint("DefaultLocale")
    public void setBaseFrequency(float freq) {
        // The operator's choice applies now, and wins over following the current station.
        toneSetFor = pick.callsign();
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
        return getFunctionCommand(order, shownStation(pick), slotSettings);
    }

    private Ft8Message getFunctionCommand(int order, TransmitCallsign to, Settings slotSettings) {
        String toCallsignStr = to.callsign;
        switch (order) {
            //transmit mode 1, BG7YOY BG7YOZ OL50
            case 1:
				return new Ft8Message(1, 0, toCallsignStr, slotSettings.myCallsign
                        , slotSettings.grid4());
            case 2:
                return new Ft8Message(1, 0, toCallsignStr, slotSettings.myCallsign, to.getSnr());
            case 3:
                return new Ft8Message(1, 0, toCallsignStr, slotSettings.myCallsign, "R" + to.getSnr());
            //transmit mode 4, BG7YOY BG7YOZ RRR
            case 4:
				return new Ft8Message(1, 0, toCallsignStr
                        , slotSettings.myCallsign, "RR73");
            //transmit mode 5, BG7YOY BG7YOZ 73
            case 5:
				return new Ft8Message(1, 0, toCallsignStr
                        , slotSettings.myCallsign, "73");
						
            //transmit mode 6, CQ BG7YOZ OL50
            case 6:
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
        int order = pick.step;
        ArrayList<FunctionOfTransmit> functions = new ArrayList<>();
        // A CQ (6) is a single message; a QSO shows the whole sequence.
        for (int i = order == 6 ? 6 : 1; i <= 6; i++) {
            FunctionOfTransmit function = new FunctionOfTransmit(i, getFunctionCommand(i), false);
            function.setCurrentOrder(order);
            functions.add(function);
        }
        functionList = functions;
        mutableFunctionsWriter.postValue(functions);
    }

    /**
     * A transmission went out in full: note it with the station it was for, whoever is chosen by now.
     * Stop and later playback invalidate it, and so does a change of the radio.
     */
    private void sentSuccessfully(Ft8Message msg, QsoBook.Pick sent, long since, long began, Settings slotSettings,
                                  int playback, Long rf) {
        Runnable completed = null;
        synchronized (qsoLock) {
            if (!msg.transmitState.isCurrent() || playback != playbackId.get() || useChannelLocked()) return;
            book.stopAfterContact = stops(slotSettings);
            if (book.sent(sent, msg.extraInfo, since, began, UtcTimer.getSystemTime(), rf, Math.round(msg.freq_hz)))
                completed = logLocked(sent.station, slotSettings);
            chooseLocked(false);
        }
        if (completed != null) completed.run();
    }

    /** Copy a completed contact under the lock; the returned task saves it outside. */
    private Runnable logLocked(QsoStation done, Settings snapshot) {
        String station = done.callsign;
        String me = snapshot.myCallsign;
        String grid = snapshot.grid4();
        String mode = bookFt4 ? "FT4" : "FT8";
        long start = done.started, end = UtcTimer.getSystemTime(), band = bookBand;
        int tx = done.ourReport, rx = done.theirReport, tone = done.toneHz;
        Long rf = done.rfHz;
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

    /** The operator picks the message to send to the station shown. */
    public void selectMessage(int order) {
        synchronized (qsoLock) {
            QsoStation station = pick.station;
            if (station == null || order == 6) book.callCq(true);
            else book.chooseStep(station, order, UtcTimer.getSystemTime());
            chooseLocked(true);
        }
        prestage();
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

    /**
     * Take in the decode of the slot that began at {@code slotUtc}, also an empty one, and choose what
     * to send next. The choice is made again when our slot starts, so a late decode still counts.
     */
    public void parseMessages(long slotUtc, List<Ft8Message> input, Settings slotSettings, RadioState state) {
        if (!session.sameSession(state) || !state.isCurrent() || state.phoneMode) return;
        String me = slotSettings.myCallsign;
        if (me == null || me.length() < 3) return;
        List<Ft8Message> messages = new ArrayList<>(input);
        // Grid and prefix lookups can block. Missing entries are directed CQs for someone else.
        Map<Ft8Message, String> grids = new java.util.IdentityHashMap<>();
        if (hunts(slotSettings)) {
            for (Ft8Message msg : messages) {
                if (msg.checkIsCQ() && !CqDirected.mayAnswer(msg.callsignTo,
                        placeOf(me), placeOf(msg.getCallsignFrom()), this::placeOf)) continue;
                grids.put(msg, msg.getMaidenheadGrid(databaseOpr));
            }
        }

        lookUpCallers(messages);
        List<String> waiting, ignored;
        List<Runnable> completed = new ArrayList<>();
        synchronized (qsoLock) {
            if (!state.isCurrent()) return;
            useChannelLocked();
            boolean ourTurnNext = UtcTimer.sequential(slotUtc, state.isFT4) != sequential;
            QsoStation calling = book.target();
            List<Heard> decode = onChannelLocked(messages, me);
            // Nothing is sent while listening, so either slot will do: take the one opposite to who we heard.
            if (!ourTurnNext && isListening() && !book.isFinishing() && (decode.stream().anyMatch(h -> h.kind == Heard.Kind.US)
                    || bestCqLocked(messages, grids, slotSettings, 1 - sequential) != null)) {
                useSlotLocked(1 - sequential);
                ourTurnNext = true;
            }
            hearLocked(decode, ourTurnNext, slotSettings, completed);
            if (ourTurnNext && hunts(slotSettings))
                book.offer(bestCqLocked(messages, grids, slotSettings, sequential));
            if (book.isOver()) stopFor(SessionStatus.Stop.DONE, null);
            QsoStation lost = book.abandoned();
            if (lost != null) {
                stopFor(SessionStatus.Stop.ABANDONED, null);
                ToastMessage.show(lost.callsign + (lost.busy ? " works someone else" : " did not answer") + ", TX is off");
            }
            chooseLocked(true);
            if (calling != null && calling.busy && pick.station != calling
                    && book.returnsTo(calling, UtcTimer.getSystemTime()))
                ToastMessage.showTx(calling.callsign + " is busy, will call it later");
            waiting = book.waiting(this::blocked, UtcTimer.getSystemTime());
            ignored = book.gaveUp();
        }
        decoded(slotUtc);
        completed.forEach(Runnable::run);
        prestage();
        GeneralVariables.SendtoSSE_field("callmelist", "");
        for (String station : waiting) GeneralVariables.SendtoSSE_field("callmelist", station);
        GeneralVariables.SendtoSSE_field("ignorelist", "");
        for (String station : ignored) GeneralVariables.SendtoSSE_field("ignorelist", station);
        GeneralVariables.SendtoSSE_field("cqcnt", String.valueOf(noReplyCount()));
        GeneralVariables.SendtoSSE_field("maxretry", String.valueOf(slotSettings.noReplyLimit));
    }

    /** The station Hunt would call from {@code ourSlot}: the best CQ, or a followed station whose contact is ending. */
    private Heard bestCqLocked(List<Ft8Message> messages, Map<Ft8Message, String> grids, Settings slotSettings,
                               int ourSlot) {
        cqScore.setPriority(slotSettings.autoFollowCQOrder);
        long now = UtcTimer.getSystemTime();
        Heard best = null;
        double highest = Double.NEGATIVE_INFINITY;
        for (Ft8Message msg : messages) {
            Heard heard = Heard.of(msg, slotSettings.myCallsign);
            if (heard == null || !grids.containsKey(msg) || heard.sequence == ourSlot
                    || (heard.kind != Heard.Kind.CQ && heard.kind != Heard.Kind.ENDING)
                    || blocked(heard.from) || !book.mayCall(heard.from, now)) continue;
            double score = cqScore.of(msg, grids.get(msg), slotSettings.grid4());
            if (score > highest) {
                highest = score;
                best = heard;
            }
        }
        return best;
    }

    /** The slot that began at {@code slotUtc} is captured and is now being decoded. */
    public void decoding(long slotUtc) {
        synchronized (qsoLock) { decodingSlot = slotUtc; }
    }

    /** Its decode is done, or was dropped. */
    public void decoded(long slotUtc) {
        synchronized (qsoLock) {
            if (decodingSlot != slotUtc) return;
            decodingSlot = -1;
            qsoLock.notifyAll();
        }
    }

    /** Our slot starts while the one before it is still being decoded: its answer is worth a short wait. */
    private void awaitDecodeLocked(boolean ft4) throws InterruptedException {
        long now = UtcTimer.getSystemTime(), slotMs = slotMs(ft4);
        long start = Math.floorDiv(now + slotMs / 2, slotMs) * slotMs;
        long deadline = System.nanoTime() + (start + DECODE_WAIT_MS - now) * 1_000_000L;
        while (decodingSlot >= 0 && Math.abs(decodingSlot - (start - slotMs)) < slotMs / 2) {
            long left = deadline - System.nanoTime();
            if (left <= 0) return;
            java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(qsoLock, left);
        }
    }

    public boolean isSynFrequency() {
        return preferences().synFrequency;
    }

    /** Transmitting is enabled, and the operator watchdog still allows it. */
    public boolean isActivated() {
        return activated && watchdog.authorized();
    }

    /** Why the app turned TX off, kept until TX is enabled; guarded by qsoLock for writing. */
    private volatile SessionStatus.Stop stopped = SessionStatus.Stop.NONE;
    private volatile String stopDetail;
    private long stoppedAt;

    public SessionStatus.Stop stopped() { return stopped; }

    /** What went wrong, in words for the operator, or null. */
    public String stopDetail() { return stopDetail; }

    /**
     * The app turns TX off, not the operator. Sending often fails shortly before the link is known
     * to be lost: then the link is the reason.
     */
    public void stopFor(SessionStatus.Stop why, String detail) {
        synchronized (qsoLock) {
            long now = SystemClock.elapsedRealtime();
            boolean explains = why == SessionStatus.Stop.LINK && stopped == SessionStatus.Stop.ERROR
                    && now - stoppedAt < 15_000;
            if (!activated && !explains) return;
            stopDetail = detail;
            stopped = why;
            stoppedAt = now;
            setActivated(false);
        }
    }

    /**
     * Why the last slot was lost before anything went on air: ERROR or LINK. NONE once a message is
     * sent. The next slot is the only retry; guarded by qsoLock.
     */
    private SessionStatus.Stop retrying = SessionStatus.Stop.NONE;
    /** The radio may have been keyed in this slot. */
    private volatile boolean keyed;

    /** Called just before the PTT command is sent. */
    public void keyed() { keyed = true; }

    /**
     * The network link is gone and will be tried again: keep TX on for one more slot. False when
     * TX is off, or was on air.
     */
    public boolean holdForLink() {
        synchronized (qsoLock) {
            if (!isActivated() || keyed) return false;
            retrying = SessionStatus.Stop.LINK;
        }
        setTransmitting(false);
        return true;
    }

    /** The link returned: a failure from now on has another reason. */
    public void linkBack() {
        synchronized (qsoLock) {
            if (retrying == SessionStatus.Stop.LINK) retrying = SessionStatus.Stop.ERROR;
        }
    }

    /** Stop once when the operator's time is up. Enabling TX meanwhile waits, so it is not undone. */
    void checkWatchdog() {
        synchronized (qsoLock) {
            if (!watchdog.expire()) return;
            stopFor(watchdog.isLocked() ? SessionStatus.Stop.LOCKED : SessionStatus.Stop.TIME, null);
        }
        GeneralVariables.log(TAG, watchdog.isLocked() ? "TX stopped: the phone stayed locked"
                : "TX stopped: the operator watchdog expired");
        ToastMessage.show(GeneralVariables.getStringFromResource(R.string.watchdog_expired));
    }

    /** The timer sleeps with the device, so it looks again at least every second, and never by the slot. */
    private void watchLocked() {
        if (watching) return;
        try {
            watchdogTimer.schedule(this::watch, Math.max(1, Math.min(1000, watchdog.remainingMs())), TimeUnit.MILLISECONDS);
            watching = true;
        } catch (RejectedExecutionException closed) {
            LogExt.d(TAG, "Watchdog closed with the session");
        }
    }

    private void watch() {
        try {
            checkWatchdog();
        } finally {
            synchronized (qsoLock) {
                watching = false;
                if (activated) watchLocked();
            }
        }
    }

    public void setActivated(boolean activated) {
        if (activated && RadioState.current().phoneMode) return;
        synchronized (qsoLock) {
            if (!activated) watchdog.disarm();
            else if (!isActivated()) watchdog.arm();
            if (activated) stopped = SessionStatus.Stop.NONE;
            if (activated != this.activated) retrying = SessionStatus.Stop.NONE;
            if (this.activated && !activated) book.stop();
            boolean changed = this.activated != activated;
            this.activated = activated;
            if (changed) chooseLocked(false);
            if (activated) watchLocked();
        }
        if (activated) prestage();
        if (!this.activated) {//force transmit off
            setTransmitting(false);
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

    /** Stations heard so far transmit in the slot we change to, so we would not hear them again. */
    private void useSlotLocked(int slot) {
        sequential = slot;
        book.useSlot(slot);
    }

    public void selectSlot(int slot) {
        synchronized (qsoLock) {
            useSlotLocked(slot & 1);
            book.callCq(false);
            chooseLocked(true);
        }
        prestage();
    }

    public void resetToCQ() { callCq(false); }

    public void selectCQ() { callCq(true); }

    private void callCq(boolean once) {
        synchronized (qsoLock) {
            useChannelLocked();
            book.callCq(once);
            chooseLocked(true);
        }
        prestage();
    }

    public void callToCallSign(String station, int otherSlot, boolean next, int snr, float frequency) {
        if (preferences().myCallsign.length() < 3) {
            ToastMessage.show("My callsign is empty");
            return;
        }
        synchronized (qsoLock) {
            if (next) useSlotLocked((otherSlot + 1) % 2);
            useChannelLocked();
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
            useChannelLocked();
            callLocked(station, -31, 0);
        }
        prestage();
    }

    public void resumeCalling() {
        if (preferences().myCallsign.length() < 3) return;
        synchronized (qsoLock) {
            useChannelLocked();
            if (pick.isCq()) return;
            callLocked(pick.callsign(), pick.station.snr, 0);
        }
        prestage();
    }

    /** Call a station by hand, going on from what it last sent us. */
    private void callLocked(String station, int snr, float frequency) {
        book.call(station, frequency, snr, 1 - sequential, UtcTimer.getSystemTime());
        chooseLocked(true);
    }

    /** The contact is done; TX stays on only to send its last message again. */
    public boolean isFinishing() {
        synchronized (qsoLock) { return book.isFinishing(); }
    }

    /** The operator already started what comes after it; a request for the last message still goes first. */
    public boolean isGoingOn() {
        synchronized (qsoLock) { return book.isGoingOn(); }
    }

    /** While a contact finishes: go on after it as Enable TX would, instead of turning TX off. */
    public void goOn() {
        synchronized (qsoLock) {
            useChannelLocked();
            book.goOn();
            chooseLocked(true);
        }
        prestage();
    }

    /** Hunt is silent until a station calls CQ. */
    public boolean isListening() {
        QsoBook.Pick now = pick;
        return now.idle && now.isCq() && !now.choosing;
    }

    /** Nothing is sent until the operator picks a caller, goes on with CQ, or the callers have gone. */
    public boolean isChoosing() { return pick.choosing; }

    private final MutableLiveData<List<Caller>> mutableCallersWriter = new MutableLiveData<>(java.util.Collections.emptyList());
    /** Who calls us and waits for the operator to pick them; empty with Call 1st on. */
    public final LiveData<List<Caller>> mutableCallers = mutableCallersWriter;
    private List<Caller> shownCallers = java.util.Collections.emptyList(); // guarded by qsoLock

    private void showCallersLocked() {
        List<Caller> callers = new ArrayList<>();
        if (operatorChooses(preferences())) {
            for (QsoStation station : book.callers(this::blocked, UtcTimer.getSystemTime())) {
                String grid = GeneralVariables.callsignAndGrids.get(station.callsign.replace("<", "").replace(">", ""));
                callers.add(new Caller(station.callsign, grid == null ? "" : grid, station.snr, statusOf(station.callsign)));
            }
        }
        if (callers.equals(shownCallers)) return;
        shownCallers = callers;
        mutableCallersWriter.postValue(callers);
    }

    private Caller.Status statusOf(String station) {
        if (GeneralVariables.checkQSLCallsign(station)) return Caller.Status.WORKED;
        CqDirected.Place place = placeOf(station);
        if (place != null && place.dxcc != null && !GeneralVariables.getDxccByPrefix(place.dxcc)) return Caller.Status.NEW_DXCC;
        return GeneralVariables.checkQSLCallsign_OtherBand(station) ? Caller.Status.NEW_BAND : Caller.Status.NEW;
    }

    /** Look up who calls us before taking the lock: a new callsign costs a database query. */
    private void lookUpCallers(List<Ft8Message> messages) {
        if (!operatorChooses(preferences())) return;
        for (Ft8Message msg : messages) if (GeneralVariables.checkIsMyCallsign(msg.getCallsignTo())) placeOf(msg.getCallsignFrom());
    }

    /** The operator changed a setting that decides who is called. */
    public void settingsChanged() {
        synchronized (qsoLock) { chooseLocked(true); }
        prestage();
    }

    /** Look again, also at who called while TX was off: whether only CQ is left to send, with nobody to pick. */
    public boolean hasNobodyToAnswer() {
        synchronized (qsoLock) {
            useChannelLocked();
            chooseLocked(false);
            return pick.isCq() && !pick.choosing;
        }
    }

    public boolean isTransmitFreeText() {
        return transmitFreeText;
    }

    public void setFreeText(String freeText) {
        this.freeText = freeText;
        prestage();
    }

    public void setTransmitFreeText(boolean transmitFreeText) {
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
            msg = getFunctionCommand(pick.step, settings);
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
            if (!state.isCurrent() || !isActivated() || txThread != null) return TransmitLink.Outcome.CANCELLED;
            if (waited) {
                long now = UtcTimer.getSystemTime();
                if (UtcTimer.sequential(now, state.isFT4) != sequential
                        || now % slotMs(state.isFT4) >= latestStartMs(state.isFT4))
                    return TransmitLink.Outcome.MISSED;
            }
            txThread = Thread.currentThread();
            keyed = false;
            playback = playbackId.incrementAndGet();
        }
        try {
            return sendSlot(state, playback);
        } finally {
            synchronized (txLock) {
                isTransmitting = false;
                keyed = false;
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
        long since, began;
        QsoBook.Pick sending;
        synchronized (qsoLock) {
            if (!state.isCurrent() || playback != playbackId.get()) return TransmitLink.Outcome.CANCELLED;
            boolean listened = isListening();
            try { awaitDecodeLocked(state.isFT4); }
            catch (InterruptedException stopped) { return TransmitLink.Outcome.CANCELLED; }
            if (!state.isCurrent() || !isActivated() || playback != playbackId.get()) return TransmitLink.Outcome.CANCELLED;
            useChannelLocked();
            chooseLocked(false);
            // Listening, it comes here in both slots: the decode just heard may ask for this one.
            if (listened && UtcTimer.sequential(UtcTimer.getSystemTime() + slotMs(state.isFT4) / 2, state.isFT4) != sequential)
                return TransmitLink.Outcome.CANCELLED;
            sending = pick;
            since = book.event();
            began = UtcTimer.getSystemTime();
            order = sending.step;
            free = transmitFreeText;
            if (sending.idle && !free) return TransmitLink.Outcome.CANCELLED;
            attempt = sending.isCq() ? 1 : sending.station.noReply + 1;
            currentMessage = msg = prepareMessage(state, settings);
        }
        TransmitLink.Result result = link.send(new TransmitLink.Job(msg, settings, order), new TransmitLink.Events() {
            @Override public boolean current() {
                return isActivated() && state.isCurrent() && playbackId.get() == playback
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
            synchronized (qsoLock) { retrying = SessionStatus.Stop.NONE; }
            if (!free) sentSuccessfully(msg, sending, since, began, settings, playback, result.rfHz);
        } else if (result.stopReason != null && playback == playbackId.get() && state.isCurrent()) {
            SessionStatus.Stop before;
            synchronized (qsoLock) {
                before = retrying;
                if (before == SessionStatus.Stop.NONE && result.retry && !keyed) {
                    retrying = SessionStatus.Stop.ERROR;
                    GeneralVariables.log(TAG, "TX skipped, one more try: " + result.stopReason);
                    ToastMessage.show("The radio did not answer. TX tries once more");
                    return result.outcome;
                }
                stopFor(before == SessionStatus.Stop.LINK ? before : SessionStatus.Stop.ERROR, result.stopReason);
            }
            ToastMessage.show(before == SessionStatus.Stop.LINK ? "Radio disconnected, TX is off" : result.stopReason);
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
		return isActivated() && currentMessage == msg && UtcTimer.sequential(now, ft4) == sequential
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
		watchdogTimer.shutdownNow();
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
			synchronized (qsoLock) {
				useSlotLocked((UtcTimer.sequential(UtcTimer.getSystemTime(), ft4) + 1) % 2);
				chooseLocked(false);
			}
			mutableSequentialWriter.setValue(sequential);
			timerSlotLen = slotLen;

			transmitSlotTimer = new UtcTimer(slotLen, new OnUtcTimer() {
				@Override
				public void doOnSecTimer(long utc) {
					RadioState state = RadioState.current();
					if (state.isFT4 == ft4 && (UtcTimer.sequential(utc, ft4) == sequential || isListening())
							&& isActivated()) {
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
        if (!session.sameSession(state) || state.phoneMode || state.band <= 0 || !isActivated()
                || isTransmitAudioActive() || !link.needsPrestage(settings)) return;
        Ft8Message message;
        synchronized (qsoLock) {
            message = prepareMessage(state, settings);
        }
        link.prestage(message);
    }

	// depending on the current call state, check whether the audio frequency needs adjusting
	private void updateTxFrequencyForCurrentState() {
		useTxFrequency(followsStation(pick.station, preferences())
				? pick.station.frequency : GeneralVariables.getBaseFrequency());

		LogExt.d(TAG, "🎯 updateTxFrequency → " + currentTxFrequency + " Hz");
		
	}
}
