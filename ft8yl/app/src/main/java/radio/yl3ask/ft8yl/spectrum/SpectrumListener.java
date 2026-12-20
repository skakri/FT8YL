package radio.yl3ask.ft8yl.spectrum;

import radio.yl3ask.ft8yl.RadioState;

import android.os.SystemClock;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import radio.yl3ask.ft8yl.FT8Common;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.wave.HamRecorder;
import radio.yl3ask.ft8yl.wave.OnGetVoiceDataDone;

/** Retains display history for the lifetime of the receiver. */
public class SpectrumListener {
    public static final int HOP_MS = 20;
    public static final int DISPLAY_MAX_HZ = 3000;
    public static final int HISTORY_MS = 30_000;
    public static final int VISIBLE_ROWS = HISTORY_MS / HOP_MS;
    public static final int SCROLL_AHEAD_ROWS = 3;
    public static final int HISTORY_ROWS = VISIBLE_ROWS + SCROLL_AHEAD_ROWS;
    // The overlap gives frequent updates while the window can still separate nearby tones.
    private static final int WINDOW_MS = 320;
    private static final int WINDOW_SAMPLES = FT8Common.SAMPLE_RATE * WINDOW_MS / 1000;
    private static final int LAST_BIN = DISPLAY_MAX_HZ * (2 * WINDOW_SAMPLES) / FT8Common.SAMPLE_RATE;

    public static final int DISPLAY_BINS = LAST_BIN + 1;
    private static final int BROADCAST_SAMPLES = FT8Common.SAMPLE_RATE * 80 / 1000;
    private static final int SHORT_SAMPLES = FT8Common.SAMPLE_RATE / 10;
    private static final int[] BLANK = new int[DISPLAY_BINS];

    public static final class Frame {
        public final long number;
        public final long utc;
        public final long receiveDialHz;
        public final int receiveSideband;
        public final int spanHz;
        public final int slotDuration;
        // The worker never mutates a published row.
        public final int[] bins;

        private Frame(long number, long utc, long receiveDialHz, ReceiveSpectrum mode, int slotDuration, int[] bins) {
            this.number = number;
            this.utc = utc;
            this.receiveDialHz = receiveDialHz;
            this.receiveSideband = mode.sideband;
            this.spanHz = mode.spanHz(slotDuration == 0);
            this.slotDuration = slotDuration;
            this.bins = bins;
        }
    }

    public static final class Annotation {
        public final long number;
        public final long frame;
        public final List<Ft8Message> messages;

        private Annotation(long number, long frame, List<Ft8Message> messages) {
            this.number = number;
            this.frame = frame;
            this.messages = new ArrayList<>(messages);
        }
    }

    public static final class AnnotationUpdate {
        public final List<Annotation> completed;
        public final Annotation early;

        private AnnotationUpdate(List<Annotation> completed, Annotation early) {
            this.completed = completed;
            this.early = early;
        }
    }

    private final MutableLiveData<Boolean> changedAnnotations = new MutableLiveData<>();
    public final LiveData<Boolean> annotationChanges = changedAnnotations;
    private Annotation earlyAnnotation;
    private final MutableLiveData<Frame> latest = new MutableLiveData<>();
    public final LiveData<Frame> spectra = latest;
    private final ArrayDeque<Frame> history = new ArrayDeque<>();
    private final ArrayDeque<Annotation> annotations = new ArrayDeque<>();
    private float[] audio = new float[WINDOW_SAMPLES];
    private final int[] shortBins = new int[SHORT_SAMPLES + 1];
    // Pending FFT windows. A backlog after a freeze (up to SILENCE_MS, before rows go blank anyway)
    // arrives in one block and queues a window per hop; a dropped window is a blank row.
    private static final int PENDING = SpectrumListener.SILENCE_MS / HOP_MS;
    private final ArrayBlockingQueue<float[]> windows = new ArrayBlockingQueue<>(PENDING);
    private long sampleTime;
    private long skewSince = -1;
    private long resumedTxAt = -1;
    private long publishedTime;
    // The display counts received time only. UTC timestamps still follow wall time.
    private volatile long lastTxAt = -1;
    private long skippedTxAt = -1;
    private final HamRecorder recorder;
    private final HamRecorder.VoiceDataMonitor monitor;
    private final BooleanSupplier receiveInput;
    private volatile long lastFrameAt;
    private volatile long lastInputAt;

    public boolean hasRecentFrame() {
        long at = lastFrameAt;
        return at != 0 && SystemClock.elapsedRealtime() - at < 1500;
    }
    // Bound pending audio without blocking capture or evicting the clock task.
    private final Semaphore capacity = new Semaphore(PENDING);
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1,
            task -> new Thread(task, "spectrum-fft"));
    private boolean skipHop;
    private final BooleanSupplier autoFloor;
    private float noise = -200;
    private long noiseContext;
    private int noiseLength;

    // A frequency-only change does not reset display history. For each FFT
    // use just the contiguous capture at the center hop's confirmed dial.
    private final long[] dialByHop = new long[WINDOW_MS / HOP_MS];
    private int samplesBuffered;
    private long receiveContext;
    private long frameNumber;
    private long annotationNumber;

    private final java.util.function.Supplier<FT8TransmitSignal> transmitter;

    public SpectrumListener(HamRecorder recorder, BooleanSupplier receiveInput,
                            java.util.function.Supplier<FT8TransmitSignal> transmitter) {
        this(recorder, receiveInput, transmitter, () -> true);
    }

    public SpectrumListener(HamRecorder recorder, BooleanSupplier receiveInput,
                            java.util.function.Supplier<FT8TransmitSignal> transmitter, BooleanSupplier autoFloor) {
        this.autoFloor = autoFloor;
        this.transmitter = transmitter;
        this.receiveInput = receiveInput;
        this.recorder = recorder;
        monitor = recorder.getVoiceData(HOP_MS, false, new OnGetVoiceDataDone() {
            @Override public void onGetDone(float[] data) { onAudio(data, 0); }
            @Override public void onGetDone(float[] data, int remaining) { onAudio(data, remaining); }
        });
        worker.scheduleWithFixedDelay(this::advanceDuringSilence, 40, 40, TimeUnit.MILLISECONDS);
    }

    // How long audio may stop before the waterfall scrolls on with blank rows. One UI freezes a
    // background app for up to 1.5 s; its audio then arrives late, and blank rows would drop it.
    static final int SILENCE_MS = 2000;

    static boolean silentFor(long millis) {
        return millis >= SILENCE_MS;
    }

    /**
     * Whether audio arriving at [arrival] no longer continues the sample clock, which expects it
     * at [expected]. Late audio is a backlog after a freeze and keeps its place in the stream,
     * unless it stays late from [lateSince] for a window (samples were lost). Audio cannot
     * arrive before it was captured, so early audio means the clock is wrong.
     */
    static boolean lostSampleClock(long arrival, long expected, long lateSince, long now) {
        return expected - arrival >= WINDOW_MS || (lateSince >= 0 && now - lateSince >= WINDOW_MS);
    }

    private static int slotDuration(RadioState radio) {
        return radio.phoneMode ? 0 : radio.isFT4
                ? FT8Common.FT4_SLOT_TIME_MILLISECOND : FT8Common.FT8_SLOT_TIME_MILLISECOND;
    }

    private static int windowLength(ReceiveSpectrum mode, int slotDuration) {
        if (slotDuration == 0)
            return mode == ReceiveSpectrum.BROADCAST ? BROADCAST_SAMPLES : SHORT_SAMPLES;
        return slotDuration == FT8Common.FT4_SLOT_TIME_MILLISECOND ? SHORT_SAMPLES : WINDOW_SAMPLES;
    }

    private static long centerTime(long end, int length) {
        return end - length * 500L / FT8Common.SAMPLE_RATE;
    }

    private void advanceDuringSilence() {
        if (frameNumber == 0) return;
        FT8TransmitSignal tx = transmitter.get();
        boolean transmitting = tx != null && tx.isTransmitAudioActive();
        long now = SystemClock.elapsedRealtime();
        if (transmitting) {
            lastTxAt = now;
            return;
        }
        if (!recorder.isRunning() || !silentFor(now - Math.max(lastInputAt, lastTxAt))) return;
        RadioState radio = RadioState.current();
        ReceiveSpectrum mode = radio.receiveSpectrum;
        int slotDuration = slotDuration(radio);
        long target = centerTime(now, windowLength(mode, slotDuration));
        // Stay on the same row grid even when the timer runs late.
        long at = publishedTime + (target - publishedTime) / HOP_MS * HOP_MS;
        if (at <= publishedTime) return;
        if (autoFloor.getAsBoolean()) noise = -200;
        publish(BLANK, UtcTimer.getSystemTime() + at - now, radio.band,
                mode, slotDuration, at, false);
    }

    private void onAudio(float[] chunk, int remaining) {
        long now = SystemClock.elapsedRealtime();
        long arrival = now - remaining * 1000L / FT8Common.SAMPLE_RATE;
        FT8TransmitSignal tx = transmitter.get();
        boolean transmitting = tx != null && tx.isTransmitAudioActive();
        RadioState radio = RadioState.current();
        ReceiveSpectrum mode = radio.receiveSpectrum;
        int slotDuration = slotDuration(radio);
        long context = radio.spectrumContext;
        int length = windowLength(mode, slotDuration);
        if (audio.length != length) {
            audio = new float[length];
            samplesBuffered = 0;
        }
        if (transmitting || !receiveInput.getAsBoolean()) {
            if (transmitting) lastTxAt = now;
            samplesBuffered = 0;
            return;
        }

        // A delayed callback can be followed by a burst of continuous PCM. Don't
        // discard the entire overlapping FFT window for a transient timing error.
        long txAt = lastTxAt;
        boolean resume = txAt > resumedTxAt;
        resumedTxAt = txAt;
        long expected = sampleTime + HOP_MS;
        if (Math.abs(arrival - expected) <= 100) skewSince = -1;
        else if (skewSince < 0) skewSince = now;
        if (resume || samplesBuffered == 0 || receiveContext != context
                || lostSampleClock(arrival, expected, skewSince, now)) {
            sampleTime = arrival;
            skewSince = -1;
            skipHop = false;
            receiveContext = context;
            samplesBuffered = 0;
            if (resume) {
                // TX is silent in display history. Prime the overlap with zeros so
                // the first fresh RX hop can scroll without reusing pre-TX audio.
                java.util.Arrays.fill(audio, 0f);
                java.util.Arrays.fill(dialByHop, radio.band);
                samplesBuffered = audio.length - chunk.length;
            }
        } else {
            sampleTime += HOP_MS;
        }
        lastInputAt = now;
        if (samplesBuffered == audio.length) {
            System.arraycopy(audio, chunk.length, audio, 0, audio.length - chunk.length);
            samplesBuffered -= chunk.length;
            System.arraycopy(dialByHop, 1, dialByHop, 0, samplesBuffered / chunk.length);
        }
        dialByHop[samplesBuffered / chunk.length] = radio.band;
        System.arraycopy(chunk, 0, audio, samplesBuffered, chunk.length);
        samplesBuffered += chunk.length;
        if (samplesBuffered == audio.length) {
            // FT8 uses a 40 ms stride, FT4 retains 20 ms for its shorter symbols.
            boolean halfRate = length == WINDOW_SAMPLES;
            if (halfRate && skipHop) {
                skipHop = false;
                return;
            }
            if (!capacity.tryAcquire()) return;
            skipHop = halfRate;
            float[] spare = windows.poll();
            float[] window = spare != null && spare.length == length ? spare : new float[length];
            long dial = copyTunedWindow(window, chunk.length);
            long at = centerTime(sampleTime, length);
            long utc = UtcTimer.getSystemTime() + at - now;
            worker.execute(() -> {
                try { addFrame(window, utc, dial, mode, slotDuration, at, context, halfRate); }
                finally { windows.offer(window); capacity.release(); }
            });
        }
    }

    private long copyTunedWindow(float[] window, int hop) {
        int count = window.length / hop;
        int first = count / 2;
        int end = first + 1;
        long dial = dialByHop[first];
        while (first > 0 && dialByHop[first - 1] == dial) first--;
        while (end < count && dialByHop[end] == dial) end++;
        int from = first * hop;
        int to = end * hop;
        java.util.Arrays.fill(window, 0, from, 0f);
        System.arraycopy(audio, from, window, from, to - from);
        java.util.Arrays.fill(window, to, window.length, 0f);
        // Soften internal edges introduced by retuning. The native Hann
        // window already tapers the two outside edges of the full capture.
        int ramp = hop / 2;
        for (int i = 0; i < ramp && (from > 0 || to < window.length); i++) {
            float gain = i / (float) (ramp - 1);
            if (from > 0) window[from + i] *= gain;
            if (to < window.length) window[to - 1 - i] *= gain;
        }
        return dial;
    }

    private void addFrame(float[] window, long utc, long dial, ReceiveSpectrum mode, int slotDuration,
                          long capturedAt, long context, boolean halfRate) {
        FT8TransmitSignal tx = transmitter.get();
        if (tx != null && tx.isTransmitAudioActive()) {
            lastTxAt = SystemClock.elapsedRealtime();
            return;
        }
        if (context != RadioState.current().spectrumContext || (frameNumber > 0 && capturedAt <= publishedTime)) return;
        if (lastTxAt >= 0 && capturedAt <= centerTime(lastTxAt, window.length)) return;
        if (noiseLength != window.length || (autoFloor.getAsBoolean()
                && (context != noiseContext || capturedAt - publishedTime > WINDOW_MS))) {
            noise = -200;
            noiseContext = context;
            noiseLength = window.length;
        }
        int[] bins = new int[LAST_BIN + 1];
        // Digital silence has no spectrum to normalize.
        for (float sample : window) {
            if (sample == 0f) continue;
            computeBins(window, bins);
            break;
        }
        lastFrameAt = capturedAt + window.length * 500L / FT8Common.SAMPLE_RATE;
        publish(bins, utc, dial, mode, slotDuration, capturedAt, halfRate);
    }

    private void publish(int[] bins, long utc, long dial, ReceiveSpectrum mode, int slotDuration,
                         long capturedAt, boolean halfRate) {
        Frame frame;
        synchronized (this) {
            Frame last = history.peekLast();
            if (last != null && (last.spanHz != mode.spanHz(slotDuration == 0)
                    || (last.receiveSideband == 0) != (mode.sideband == 0))) {
                // Both renderers must drop old rows when their coordinates change.
                history.clear();
                annotations.clear();
                earlyAnnotation = null;
                frameNumber++; // mark discontinuity for the GPU and Canvas ring buffers
            }
            // Skip the TX interval once, even if the recorder stopped delivering callbacks.
            // Keep a genuine post-TX outage visible if RX never returned.
            long txAt = lastTxAt;
            if (txAt > skippedTxAt) {
                long end = centerTime(txAt, windowLength(mode, slotDuration));
                if (capturedAt > end) {
                    skippedTxAt = txAt;
                    publishedTime = capturedAt - end < WINDOW_MS ? capturedAt - HOP_MS : end;
                }
            }
            // Recover dropped jobs and disconnected periods on the next RX row.
            long hops = history.isEmpty() ? 1 : Math.round((capturedAt - publishedTime) / (double) HOP_MS);
            for (long gap = Math.min(HISTORY_ROWS, hops) - 1; gap > 0; gap--) {
                // Hold each FT8 spectrum for two display rows. Missing windows stay blank.
                int[] row = halfRate && gap == 1 ? bins : BLANK;
                history.addLast(new Frame(++frameNumber, utc - gap * HOP_MS, dial, mode, slotDuration, row));
            }
            publishedTime = capturedAt;
            frame = new Frame(++frameNumber, utc, dial, mode, slotDuration, bins);
            history.addLast(frame);
            while (history.size() > HISTORY_ROWS) {
                history.removeFirst();
            }
            while (!annotations.isEmpty() && annotations.getFirst().frame < history.getFirst().number) {
                annotations.removeFirst();
            }
        }
        latest.postValue(frame);
    }

    private void computeBins(float[] window, int[] bins) {
        // Only 100 ms FT4/phone windows need resampling to the common 1921 columns.
        int[] visible = window.length == SHORT_SAMPLES ? shortBins : bins;
        // The bundled FFT shares its workspace between invocations.
        synchronized (SpectrumListener.class) {
            noise = Ft8DecodedMessage.getFFTDataInt(window, visible, noise, autoFloor.getAsBoolean());
        }
        if (visible != bins) resample(visible, bins);
    }

    public List<Frame> framesAfter(long number) {
        return framesAfter(number, Long.MAX_VALUE);
    }

    public synchronized List<Frame> framesAfter(long number, long through) {
        List<Frame> result = new ArrayList<>();
        Iterator<Frame> backwards = history.descendingIterator();
        while (backwards.hasNext()) {
            Frame frame = backwards.next();
            if (frame.number <= number) {
                break;
            }
            if (frame.number <= through) {
                result.add(frame);
            }
        }
        Collections.reverse(result);
        return result;
    }

    public synchronized void setEarlyMessages(List<Ft8Message> messages) {
        Frame frame = history.peekLast();
        Annotation preview = frame == null || frame.slotDuration == 0 || messages.isEmpty() ? null
                : new Annotation(0, frame.number, messages);
        if (preview == null && earlyAnnotation == null) return;
        earlyAnnotation = preview;
        changedAnnotations.postValue(true);
    }

    public synchronized void addMessages(List<Ft8Message> messages) {
        Frame frame = history.peekLast();
        if (frame == null || frame.slotDuration == 0 || messages.isEmpty()) return;
        Ft8Message first = messages.get(0);
        long anchor = frame.number;
        if (earlyAnnotation != null) {
            Ft8Message preview = earlyAnnotation.messages.get(0);
            if (preview.band == first.band && preview.signalFormat == first.signalFormat
                    && preview.getSlotStartUtc() == first.getSlotStartUtc()
                    && earlyAnnotation.frame >= history.getFirst().number) {
                anchor = earlyAnnotation.frame;
            }
            earlyAnnotation = null;
        }
        annotations.addLast(new Annotation(++annotationNumber, anchor, messages));
        changedAnnotations.postValue(true);
    }

    public synchronized AnnotationUpdate annotationsAfter(long number) {
        List<Annotation> result = new ArrayList<>();
        for (Annotation annotation : annotations) {
            if (annotation.number > number) {
                result.add(annotation);
            }
        }
        return new AnnotationUpdate(result, earlyAnnotation);
    }

    public void close() {
        if (monitor != null) {
            recorder.deleteVoiceDataMonitor(monitor);
        }
        worker.shutdownNow();
    }

    /** Fill display columns while retaining narrow peaks when the view is smaller than the FFT. */
    public static void resample(int[] bins, int[] columns) {
        if (columns.length <= bins.length) {
            for (int x = 0; x < columns.length; x++) {
                int start = x * bins.length / columns.length;
                int end = (x + 1) * bins.length / columns.length;
                int peak = bins[start];
                for (int i = start + 1; i < end; i++) {
                    peak = Math.max(peak, bins[i]);
                }
                columns[x] = peak;
            }
        } else {
            for (int x = 0; x < columns.length; x++) {
                float bin = x * (bins.length - 1f) / (columns.length - 1);
                int start = (int) bin;
                int end = Math.min(start + 1, bins.length - 1);
                columns[x] = Math.round(bins[start] + (bins[end] - bins[start]) * (bin - start));
            }
        }
    }
}
