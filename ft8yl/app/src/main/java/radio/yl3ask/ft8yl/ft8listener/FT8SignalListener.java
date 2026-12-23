package radio.yl3ask.ft8yl.ft8listener;

import radio.yl3ask.ft8yl.RadioState;

import radio.yl3ask.ft8yl.settings.Settings;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import android.util.Log;
import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8Message;

import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.wave.OnGetVoiceDataDone;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import android.os.SystemClock;
import android.os.Trace;
import android.os.Handler;
import android.os.Looper;

import java.util.UUID;

/**
 * Captures audio for UTC-aligned decode slots and publishes decoded messages.
 *
 * @author BGY70Z
 */
public class FT8SignalListener {
    private final RadioState session = RadioState.current();
    private static final String TAG = "FT8SignalListener";
    // FT8 capture begins 500 ms into the slot.
    private static final int FT8_EARLY_CAPTURE_MS = 11_300;
    private static final int FT8_FAST_DECODE = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final String instanceId = UUID.randomUUID().toString().substring(0, 6);
	
    private volatile boolean listening;
    private Runnable nextCapture;
    private final java.util.concurrent.atomic.AtomicLong timerGeneration = new java.util.concurrent.atomic.AtomicLong();
    private final SlotCaptureGate slotCaptureGate = new SlotCaptureGate();
    private final radio.yl3ask.ft8yl.dsp.DspWorker dspWorker = new radio.yl3ask.ft8yl.dsp.DspWorker();
    // These buffers are owned exclusively by the DSP worker.
    private ByteBuffer ft8Buffer;
    //private HamRecorder hamRecorder;
    private final OnFt8Listen onFt8Listen;//event fired when listening starts and when decoding ends
    private OnWaveDataListener onWaveDataListener;

    private DatabaseOpr db;

    private final A91List a91List = new A91List();//a91 list

    //static {
        //System.loadLibrary("ft8cn");
    //}

    public interface OnWaveDataListener {
        /** {@code startMonoMs}: when the capture begins, as {@code System.nanoTime()} in ms. */
        void captureSlot(int duration, long startMonoMs, int checkpointMs,
                         OnGetVoiceDataDone onCheckpoint, OnGetVoiceDataDone onDone);
    }

    private final java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter;

    public FT8SignalListener(DatabaseOpr db,
                             java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter,
                             OnFt8Listen onFt8Listen) {
        this.transmitter = transmitter;
        //this.hamRecorder = hamRecorder;
        this.onFt8Listen = onFt8Listen;
        this.db = db;
    }

    public synchronized void startListen() {
        RadioState state = RadioState.current();
        if (listening || state.phoneMode || !session.sameSession(state)) return;
        listening = true;
        restartTimer();
    }

    /** Discard work captured for an obsolete radio session or frequency. */
    public void invalidateDsp() {
        dspWorker.invalidate();
        if (onFt8Listen != null) onFt8Listen.onEarlyDecode(new ArrayList<>());
    }

    public synchronized void stopListen() {
        listening = false;
        timerGeneration.incrementAndGet();
        cancelNextCapture();
        invalidateDsp();
    }

    /** Permanently release the listener after its owner is destroyed. */
    public void close() {
        stopListen();
        dspWorker.close();
    }

    public boolean isListening() {
        return listening;
    }

    private void captureSlot(long utc, long captureUtc, long ticket, long slot, boolean scheduledFt4) {
        if (timerGeneration.get() != ticket || !slotCaptureGate.claim(ticket, utc, slot)) return;
        LogExt.d(TAG, "Receive capture " + UtcTimer.getTimeStr(utc));
        final radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal transmit = transmitter.get();
        if (transmit == null || timerGeneration.get() != ticket) return;
        RadioState radio = RadioState.current();
        if (!session.sameSession(radio) || radio.phoneMode || radio.isFT4 != scheduledFt4) return;
        transmit.announceSlot();
        Settings slotSettings = preferences();

        // Reserve time after capture for decode and preparation for the next slot.
        int duration = (int) slot - (scheduledFt4 ? 1600 : 1200);
        // Capture from the scheduled moment even if this callback ran late; see AudioHistory.
        long startMonoMs = System.nanoTime() / 1_000_000L + (captureUtc - UtcTimer.getSystemTime());
        final long recordedBand = radio.band;
        if (onWaveDataListener == null) return;

        long captureGeneration = dspWorker.generation();
        BooleanSupplier slotIsCurrent = () -> timerGeneration.get() == ticket
                && dspWorker.isCurrent(captureGeneration)
                && radio.isCurrent() && transmitter.get() == transmit;
        if (scheduledFt4 || onFt8Listen == null || transmit.isTransmitting()) {
            onWaveDataListener.captureSlot(duration, startMonoMs, 0, null, data -> {
                if (slotIsCurrent.getAsBoolean()) decodeFt8(utc, data, slotSettings, radio, slotIsCurrent);
            });
            return;
        }

        AtomicBoolean finalCaptureReady = new AtomicBoolean();
        long earlyDeadline = TimeUnit.MILLISECONDS.toNanos(startMonoMs + duration - 500);
        BooleanSupplier canPreview = () -> slotIsCurrent.getAsBoolean()
                && !finalCaptureReady.get()
                && System.nanoTime() < earlyDeadline
                && !transmit.isTransmitting();
        onWaveDataListener.captureSlot(duration, startMonoMs, FT8_EARLY_CAPTURE_MS,
                snapshot -> decodeEarlyFt8(utc, recordedBand, snapshot, canPreview, slotSettings),
                data -> {
                    finalCaptureReady.set(true);
                    if (slotIsCurrent.getAsBoolean()) decodeFt8(utc, data, slotSettings, radio, slotIsCurrent);
                });
    }

    private void decodeEarlyFt8(long utc, long band, float[] snapshot, BooleanSupplier canPreview, Settings slotSettings) {
        if (!canPreview.getAsBoolean()) return;
        dspWorker.submit(ticket -> {
            if (!canPreview.getAsBoolean()) return;
            ArrayList<Ft8Message> messages;
            Trace.beginSection("FT8YL FT8 early decode");
            try {
                messages = runDecode(snapshot, utc, true, false, band, FT8_FAST_DECODE, slotSettings.myCallsign);
            } finally {
                Trace.endSection();
            }
            if (!messages.isEmpty()) {
                mainHandler.post(() -> {
                    if (!canPreview.getAsBoolean()) return;
                    LogExt.d(TAG, "FT8 early rows: " + messages.size());
                    onFt8Listen.onEarlyDecode(messages);
                    mainHandler.postDelayed(() -> {
                        if (dspWorker.isCurrent(ticket)) onFt8Listen.onEarlyDecode(new ArrayList<>());
                    }, 3500);
                });
            }
        }, false);
    }

    public void decodeFt8(long utc, float[] voiceData) {
        long timer = timerGeneration.get();
        RadioState radio = RadioState.current();
        decodeFt8(utc, voiceData, preferences(), radio, () -> radio.isCurrent() && timer == timerGeneration.get());
    }

    private void decodeFt8(long utc, float[] voiceData, Settings slotSettings,
                           RadioState radio, BooleanSupplier valid) {
        if (radio.phoneMode || !session.sameSession(radio) || !valid.getAsBoolean()) return;

		LogExt.d(TAG , instanceId+" decodeFt8" + UtcTimer.getTimeStr(UtcTimer.getSystemTime()) );
        final boolean ft4 = radio.isFT4;
        final long band = radio.band;
        final radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal transmit = transmitter.get();
        if (transmit != null) transmit.decoding(utc); // our next slot may wait a moment for it
        dspWorker.submit(ticket -> {
            try {
            if (!dspWorker.isCurrent(ticket) || !valid.getAsBoolean()) return;
                long startedMs = SystemClock.elapsedRealtime();
                if (onFt8Listen != null) {
                    onFt8Listen.beforeListen(utc);
                }

				ArrayList<Ft8Message> allMsg = new ArrayList<>();
				ArrayList<Ft8Message> msgs;
                Trace.beginSection(ft4 ? "FT8YL FT4 decode" : "FT8YL FT8 decode");
                try {
                    msgs = runDecode(voiceData, utc, false, ft4, band, slotSettings.deepDecodeMode, slotSettings.myCallsign);
                } finally {
                    Trace.endSection();
                }

                if (!dspWorker.isCurrent(ticket) || !valid.getAsBoolean()) return;
                addMsgToList(allMsg, msgs);
                if (msgs.isEmpty()) {
                    double energy = 0;
                    for (float sample : voiceData) energy += sample * sample;
                    double rms = Math.sqrt(energy / Math.max(1, voiceData.length));
                    LogExt.d(TAG, "No decode for " + UtcTimer.getTimeStr(utc)
                            + ", samples=" + voiceData.length + ", RMS=" + rms);
                }
                long durationMs = SystemClock.elapsedRealtime() - startedMs;
                if (onFt8Listen != null && dspWorker.isCurrent(ticket) && valid.getAsBoolean()) {
                    onFt8Listen.afterDecode(utc, averageOffset(allMsg), radio, durationMs, msgs, false, slotSettings);
                }
                Log.d(TAG, "Decode took " + durationMs + " ms");
            } finally {
                if (transmit != null) transmit.decoded(utc);
            }
        }, true);
    }

	/** [early]: the start of the slot; its decodes are carried into the slot's final decode. */
	private ArrayList<Ft8Message> runDecode(float[] voiceData, long utc, boolean early, boolean ft4, long band, int decodeMode, String myCallsign) {
        ArrayList<Ft8Message> ft8Messages = new ArrayList<>();
        Ft8Message ft8Message = new Ft8Message(ft4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE);

		LogExt.d(TAG , "runDecode New---------------------");

		int bufBytes = voiceData.length * 4;
        if (ft8Buffer == null || ft8Buffer.capacity() != bufBytes)
            ft8Buffer = ByteBuffer.allocateDirect(bufBytes).order(ByteOrder.nativeOrder());
        ByteBuffer buf = ft8Buffer;
        buf.clear();
        buf.asFloatBuffer().put(voiceData);

		LogExt.i(TAG, "decodeFromVoice, decode mode " + decodeMode);
		
		Ft8DecodedMessage[] messages;
        Trace.beginSection("FT8YL native decode");
        try {
            // Compound callsigns address us by hash only: keep ours in the decoder's table.
            if (myCallsign != null) Ft8DecodedMessage.saveCallsign(myCallsign.trim().toUpperCase());
            messages = Ft8DecodedMessage.decodeFromVoice(buf, 256, decodeMode, ft4, utc, early);
        } finally {
            Trace.endSection();
        }

        ft8Message.utcTime = utc;
        ft8Message.band = band;
		ft8Message.isValid=true;
		ft8Message.callsignFrom="";
		ft8Message.callsignTo="";

        a91List.clear();

		for (Ft8DecodedMessage msg : messages) {
			
			Ft8Message newmsg = new Ft8Message(ft8Message);// copy: hashed callsigns may replace <...>
			LogExt.i(TAG,  " ➡️ " +msg.callsignTo + " "+ msg.callsignFrom + " "+msg.maidenGrid+" SNR:" + msg.snr + " I3:"+ msg.i3 + " N3:"+msg.n3 +" Time:"+msg.time_sec+ " "+myCallsign);
			
			newmsg.callsignFrom=msg.callsignFrom;
			
			if( msg.callsignFrom != null && msg.callsignFrom.equalsIgnoreCase(myCallsign) ) // skip my own transmissions
				continue;
			
			newmsg.callsignTo=msg.callsignTo;
			newmsg.maidenGrid=msg.maidenGrid;
			newmsg.extraInfo=msg.maidenGrid;
			newmsg.signalFormat=ft4 ? FT8Common.FT4_MODE : FT8Common.FT8_MODE ;

			newmsg.snr=msg.snr;
			newmsg.i3=msg.i3;
			newmsg.n3=msg.n3;
			
			newmsg.time_sec=msg.time_sec;
			newmsg.freq_hz=msg.freq_hz;
			
			newmsg.isValid=true;

			ft8Messages.add(newmsg);
		}

		return ft8Messages;
    }

    /**
     * Compute the average time offset
     *
     * @param messages message list
     * @return offset
     */
    private float averageOffset(ArrayList<Ft8Message> messages) {
        if (messages.size() == 0) return 0f;
        float dt = 0;
        //int dtAverage = 0;
        for (Ft8Message msg : messages) {
            dt += msg.time_sec;
        }
        return dt / messages.size();
    }

    /**
     * Add messages to the list
     *
     * @param allMsg message list
     * @param newMsg new message
     */
    private void addMsgToList(ArrayList<Ft8Message> allMsg, ArrayList<Ft8Message> newMsg) {
		LogExt.d(TAG  , "addMsgToList");
        // Native deep decoding may return the same message at successive search
        // offsets. Keep the first result: later duplicates have progressively
        // shifted timestamps and otherwise bias the displayed time delta.
        for (int i = 0; i < newMsg.size(); i++) {
			
			Ft8Message msg=newMsg.get(i);
			//LogExt.d(TAG , "To:String:"+msg.toString() );
			//LogExt.d(TAG , "getMessageText():"+msg.getMessageText() );
			//LogExt.d(TAG , "Modi:"+msg.getModifier() );

            if (checkMessageSame(allMsg, newMsg.get(i))) {
                newMsg.remove(i--);
            } else {

                allMsg.add(newMsg.get(i));
            }
        }
    }

    /**
     * Check whether a message with the same content is already in the list
     *
     * @param ft8Messages message list
     * @param ft8Message  message
     * @return boolean
     */
    private boolean checkMessageSame(ArrayList<Ft8Message> ft8Messages, Ft8Message ft8Message) {
        for (Ft8Message msg : ft8Messages) {
            if (msg.getMessageText().equals(ft8Message.getMessageText())) {
                if (msg.snr < ft8Message.snr) {
                    msg.snr = ft8Message.snr;
                }
                return true;
            }
        }
        return false;
    }

    public void setOnWaveDataListener(OnWaveDataListener onWaveDataListener) {
        this.onWaveDataListener = onWaveDataListener;
    }

    public synchronized void restartTimer() {
        RadioState state = RadioState.current();
        if (state.phoneMode || !session.sameSession(state)) return;
        long ticket = timerGeneration.incrementAndGet();
        cancelNextCapture();
        invalidateDsp();
        slotCaptureGate.reset(ticket);
        if (!listening) return;

        boolean ft4 = state.isFT4;
        long slotLength = ft4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND
                : FT8Common.FT8_SLOT_TIME_MILLISECOND;
        int captureOffset = ft4 ? 0 : 500;
        // On a (re)start, join the current slot only if its capture has barely begun: the history
        // before this moment may be from another band or mode.
        long maxLateness = ft4 ? 100 : 200;
        long now = UtcTimer.getSystemTime();
        long slotUtc = now - Math.floorMod(now, slotLength);
        if (now - (slotUtc + captureOffset) > maxLateness) slotUtc += slotLength;
        scheduleCapture(ticket, ft4, slotLength, captureOffset, slotUtc);
    }

    private void cancelNextCapture() {
        if (nextCapture != null) {
            mainHandler.removeCallbacks(nextCapture);
            nextCapture = null;
        }
    }

    private boolean timerCurrent(long ticket, boolean ft4) {
        RadioState state = RadioState.current();
        return ticket == timerGeneration.get() && listening && session.sameSession(state)
                && !state.phoneMode && ft4 == state.isFT4;
    }

    private synchronized void scheduleCapture(long ticket, boolean ft4, long slotLength,
            int captureOffset, long slotUtc) {
        if (!timerCurrent(ticket, ft4)) return;
        long captureUtc = slotUtc + captureOffset;
        nextCapture = () -> {
            if (!timerCurrent(ticket, ft4)) return;
            long now = UtcTimer.getSystemTime();
            if (now < captureUtc) {
                // Correct for a clock adjustment after the callback was posted.
                scheduleCapture(ticket, ft4, slotLength, captureOffset, slotUtc);
                return;
            }

            long latestSlotUtc = now - Math.floorMod(now - captureOffset, slotLength) - captureOffset;
            long targetSlotUtc = Math.max(slotUtc, latestSlotUtc);
            // One UI pauses a backgrounded app for 1-3 s; the recorder's history still holds the
            // slot's start, so a late callback captures the slot instead of skipping it.
            long lateLimit = ft4 ? 1_500 : 3_000;
            if (now - (targetSlotUtc + captureOffset) <= lateLimit) {
                captureSlot(targetSlotUtc, targetSlotUtc + captureOffset, ticket, slotLength, ft4);
            } else {
                LogExt.d(TAG, "Receive capture too late for " + UtcTimer.getTimeStr(targetSlotUtc));
            }
            scheduleCapture(ticket, ft4, slotLength, captureOffset, targetSlotUtc + slotLength);
        };
        mainHandler.postDelayed(nextCapture, Math.max(0, captureUtc - UtcTimer.getSystemTime()));
    }
}
