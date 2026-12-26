package radio.yl3ask.ft8yl.digibrig;

import radio.yl3ask.ft8yl.RadioState;

import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.radio.RadioController;

import radio.yl3ask.ft8yl.connector.BaseRigConnector;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Digibrig CAT and PCM transport. Audio still needs playout and sample-rate conversion. */
public final class DigibrigConnector extends BaseRigConnector {
    private static final String TAG = "Digibrig";
    private static final long CAT_RX_SETTLE_MILLIS = 100;
    public interface AudioListener {
        /** One 10 ms block of 12 kHz mono float audio for the FT8 decoder. */
        void onAudioFrame(float[] pcm);
    }

    private final String address;
    private final byte[] certificate;
    private final String token;
    private final int baud;
    private final int modelId;
    private final int civAddress;
    private volatile HamlibCatSession hamlibCat;
    private volatile RadioController.Policy policy = RadioController.Policy.FIXED_DIAL;

    private volatile RadioController.Settings settings;
    public void setSettings(RadioController.Settings value) { settings = value; }

    public RadioController.Policy txPolicy() { return policy; }

    public void setTxPolicy(RadioController.Policy value) {
        policy = value;
        invalidatePreparedTransmit();
    }
    private final PreparedTransmitCache preparedCache = new PreparedTransmitCache();
    /** A temporary TX dial whose restore failed or was cut off; retried, also by a later session, before the next preparation. */
    private volatile RadioController.Plan unrestored;
    private final Object preparationLock = new Object();
    private final Object prestageLock = new Object();
    private final ScheduledExecutorService prestageExecutor = Executors.newSingleThreadScheduledExecutor();
    private long settlingSession;
    private long prestageAfterMillis;
    private final RadioState radioSession = RadioState.current();
    private volatile PrestageRequest preparedFor;

    private final class PrestageRequest {
        final RadioState state = RadioState.current();
        final radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal owner = transmitter.get();
        final long session, receiveHz;
        final int audioHz;
        PrestageRequest(long session, long receiveHz, int audioHz) {
            this.session = session; this.receiveHz = receiveHz; this.audioHz = audioHz;
        }
        boolean matches(PrestageRequest other) {
            return other != null && state == other.state && owner == other.owner && session == other.session
                    && receiveHz == other.receiveHz && audioHz == other.audioHz;
        }
    }
    private PrestageRequest pendingPrestage, runningPrestage;
    private boolean drainingPrestage;
    private final AudioListener audioListener;
    private volatile AudioListener phoneMonitor;
    private volatile int receiveHz = 12000;
    private final Object rateLock = new Object();

    public void setPhoneMonitor(AudioListener listener) { phoneMonitor = listener; }

    public void setReceiveRate(int hz) {
        if (hz != 12000 && hz != 48000) throw new IllegalArgumentException("Invalid receive rate");
        receiveHz = hz;
        long session = handle;
        if (session == 0 || !active.get()) return;
        try {
            prestageExecutor.execute(() -> {
                try { applyRate(session); }
                catch (IOException error) { failSession(session, error); }
            });
        } catch (RejectedExecutionException closed) { /* Session ended. */ }
    }

    private void applyRate(long session) throws IOException {
        synchronized (rateLock) {
            if (!active.get() || handle != session) return;
            int hz = receiveHz;
            DigibrigNative.setReceiveRate(session, hz);
            android.util.Log.i(TAG, "Requested Digibrig capture rate " + hz + " Hz");
        }
    }
    private final Runnable onAuthenticated;
    private final Runnable onSessionLost;
    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicBoolean started = new AtomicBoolean();
    private final ScheduledExecutorService playout = Executors.newSingleThreadScheduledExecutor();
    private volatile long handle;

    /** Worker only. Width zero with a positive dial requests router-local capture
     * (empty ACK or null if unsupported). Zero dial and width close the stream. */
    public byte[] spectrumRow(long dial, int width, int span, float center, boolean restore) throws IOException {
        long session = handle;
        if (session == 0) throw new IOException("Digibrig disconnected");
        byte[] row = DigibrigNative.spectrumRow(session, dial, width, span, center, restore);
        if (handle != session) throw new IOException("Digibrig session changed");
        return row;
    }

    private volatile ReceiveStream receiveStream;
    private static final long AUDIO_GAP_MS = 1000;
    private static final long AUDIO_TIMEOUT_MS = 5000;

    private static final class ReceiveStream {
        final long session;
        final long openedAt = android.os.SystemClock.uptimeMillis();
        volatile long lastPacketAt;
        // The reader publishes completed gaps. The render thread drains them once per window.
        final AtomicLong maxReadGap = new AtomicLong();
        long lastRenderAt, maxRenderGap;
        final PlayoutClock clock = new PlayoutClock();
        long statsDueAt, statsStartedAt, decoderSamples;
        int emptyTicks, largestBlock;
        long[] lastStats;

        ReceiveStream(long session) { this.session = session; }
    }

    // Native playout can return many 10 ms frames after a stall. The fixed-rate
    // executor can also replay missed ticks. Charge both to one sample clock.
    static final class PlayoutClock {
        private long nextMs = -1;

        boolean due(long now) {
            return nextMs < 0 || now + 4 >= nextMs;
        }

        void rendered(long now, int samples) {
            long duration = samples * 1000L / 12000;
            // Keep at most the native buffer's three seconds of catch-up debt.
            // A network burst alone must never postpone the next regular tick.
            long start = nextMs < 0 ? now : Math.max(nextMs, now - 3000);
            nextMs = Math.min(now + 10, start + duration);
        }
    }

    public boolean hasRecentAudio() {
        return hasRecentAudio(AUDIO_GAP_MS);
    }

    /** Whether audio arrived within {@code withinMs}; uptime runs on through an app freeze. */
    public boolean hasRecentAudio(long withinMs) {
        ReceiveStream stream = receiveStream;
        if (stream == null || handle != stream.session) return false;
        long last = stream.lastPacketAt;
        return last != 0 && android.os.SystemClock.uptimeMillis() - last < withinMs;
    }

    /** This session's transmitter; prepared plans and staged audio belong to the one that asked. */
    private final java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter;

    public boolean isRetryingConnection() {
        return active.get() && !isConnected();
    }

    public DigibrigConnector(int controlMode, String address, byte[] certificate, String token,
                              int baud, int modelId, int civAddress, AudioListener audioListener, Runnable onAuthenticated, Runnable onSessionLost,
                              java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter) {
        super(controlMode);
        this.transmitter = transmitter;
        this.address = address;
        this.certificate = certificate.clone();
        this.token = token;
        this.baud = baud;
        this.modelId = modelId;
        this.civAddress = civAddress;
        this.audioListener = audioListener;
        this.onAuthenticated = onAuthenticated;
        this.onSessionLost = onSessionLost;
    }

    @Override public void connect() {
        if (!started.compareAndSet(false, true)) return;
        active.set(true);
        // Receive audio threads run at audio priority too, so throttling starves them less.
        playout.execute(() -> android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO));
        playout.scheduleAtFixedRate(() -> {
            long session = handle;
            if (session != 0) renderAudio(session);
        }, 0, 10, TimeUnit.MILLISECONDS);
        new Thread(this::connectLoop, "digibrig-connect").start();
    }

    private void connectLoop() {
        long retryMillis = 1000;
        while (active.get()) {
            long opened = 0;
            try {
                opened = DigibrigNative.connect(address, certificate, token);
                synchronized (this) {
                    if (!active.get()) { DigibrigNative.close(opened); return; }
                    handle = opened;
                }
                DigibrigNative.setBaud(opened, baud);
                applyRate(opened);
                final long session = opened;
                HamlibCatSession cat = new HamlibCatSession(session, error -> failSession(session, error));
                synchronized (this) {
                    if (!active.get() || handle != session) {
                        cat.close();
                        throw new IOException("Digibrig session ended during setup");
                    }
                    hamlibCat = cat;
                }
                cat.open(modelId, civAddress);
                if (active.get() && onAuthenticated != null) onAuthenticated.run();
                synchronized (this) {
                    // Fall through to the retry wait: an immediate reconnect would reopen the serial
                    // port, and with it pulse the G90's PTT line, about once a second.
                    if (!active.get() || handle != session)
                        throw new IOException("Digibrig session ended during setup");
                    ReceiveStream stream = new ReceiveStream(session);
                    receiveStream = stream;
                    startReader("digibrig-audio", () -> readAudio(stream));
                    android.util.Log.i(TAG, "Authenticated Digibrig session established");
                    getOnConnectorStateChanged().onConnected();
                    long establishedAt = android.os.SystemClock.elapsedRealtime();
                    while (active.get() && handle == session) wait();
                    // Only a session that lasted resets the backoff, not one the router drops at once.
                    if (android.os.SystemClock.elapsedRealtime() - establishedAt >= 30_000) retryMillis = 1000;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException error) {
                if (opened != 0) failSession(opened, error);
                else if (active.get()) android.util.Log.w(TAG, "Digibrig reconnect failed: " + error.getMessage());
            }
            synchronized (this) {
                if (!active.get()) break;
                try { wait(retryMillis); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            }
            retryMillis = Math.min(retryMillis * 2, 30000);
        }
    }

    private void startReader(String name, Runnable work) {
        new Thread(work, name).start();
    }

    private void readAudio(ReceiveStream stream) {
        long session = stream.session;
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        try {
            boolean first = true;
            while (active.get() && handle == session) {
                DigibrigNative.bufferAudio(session);
                long previous = stream.lastPacketAt;
                stream.lastPacketAt = android.os.SystemClock.uptimeMillis();
                if (previous != 0)
                    stream.maxReadGap.accumulateAndGet(stream.lastPacketAt - previous, Math::max);
                if (first) {
                    android.util.Log.i(TAG, "Receiving Digibrig audio datagrams");
                    first = false;
                }
            }
        } catch (IOException | RuntimeException error) {
            failSession(session, error);
        }
    }

    // A resync drops the backlog and shifts the timeline, so the slot decodes nothing. A missing
    // frame is silence in its place, and the refill after it pauses delivery. Check once a second.
    private void logReceiveLoss(ReceiveStream stream, long now) throws IOException {
        stream.statsDueAt = now + 1000;
        long[] stats = DigibrigNative.receiveStats(stream.session);
        long[] last = stream.lastStats;
        stream.lastStats = stats;
        long lastRead = stream.lastPacketAt;
        long readGap = stream.maxReadGap.getAndSet(0);
        long renderGap = stream.maxRenderGap;
        stream.maxRenderGap = 0;
        long elapsed = now - stream.statsStartedAt;
        long delivered = stream.decoderSamples;
        int empty = stream.emptyTicks, largest = stream.largestBlock;
        stream.statsStartedAt = now;
        stream.decoderSamples = 0;
        stream.emptyTicks = stream.largestBlock = 0;
        if (last == null) return;
        long missing = stats[0] - last[0], late = stats[1] - last[1], resyncs = stats[2] - last[2],
                refills = stats[3] - last[3];
        if (resyncs > 0 || missing > 0 || late > 0 || refills > 0)
            android.util.Log.w(TAG, "Receive audio: " + missing + " frames missing (silence), "
                    + late + " late (dropped), " + refills + " refill waits, "
                    + resyncs + " resyncs (backlog dropped, timeline shifted)"
                    + " window_ms=" + elapsed + " decoder_samples_12k=" + delivered
                    + " empty_ticks=" + empty + " max_block_samples=" + largest
                    + " max_read_gap_ms=" + readGap + " max_render_gap_ms=" + renderGap
                    + " read_age_ms=" + (lastRead == 0 ? -1 : Math.max(0, now - lastRead)));
    }

    private void renderAudio(long session) {
        if (!active.get() || handle != session) return;
        try {
            ReceiveStream stream = receiveStream;
            if (stream == null || stream.session != session) return;
            long last = stream.lastPacketAt;
            if (android.os.SystemClock.uptimeMillis() - (last == 0 ? stream.openedAt : last) >= AUDIO_TIMEOUT_MS)
                throw new IOException("No receive audio packets for 5 seconds");
            long now = android.os.SystemClock.uptimeMillis();
            if (!stream.clock.due(now)) return;
            if (stream.lastRenderAt != 0)
                stream.maxRenderGap = Math.max(stream.maxRenderGap, now - stream.lastRenderAt);
            stream.lastRenderAt = now;
            AudioListener monitor = phoneMonitor;
            float[] samples = DigibrigNative.renderAudio(session, monitor != null);
            int decoded = monitor == null ? samples.length : samples.length / 5;
            stream.clock.rendered(now, decoded);
            stream.decoderSamples += decoded;
            if (decoded == 0) stream.emptyTicks++;
            stream.largestBlock = Math.max(stream.largestBlock, decoded);
            if (now >= stream.statsDueAt) logReceiveLoss(stream, now);
            if (samples.length == 0) return; // the buffer is refilling; nothing to deliver
            // Keep decoder timing continuous without feeding it TX leakage.
            radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal sending = transmitter.get();
            if (sending != null && sending.isTransmitAudioActive()) java.util.Arrays.fill(samples, 0f);
            if (!active.get() || handle != session) return;
            if (monitor != null && phoneMonitor == monitor)
                monitor.onAudioFrame(java.util.Arrays.copyOfRange(samples, decoded, samples.length));
            if (audioListener != null)
                audioListener.onAudioFrame(monitor == null ? samples : java.util.Arrays.copyOf(samples, decoded));
        } catch (IOException | RuntimeException error) {
            failSession(session, error);
        }
    }

    @Override protected void onSendData(byte[] data) {
        android.util.Log.e(TAG, "Rejected legacy CAT write while Hamlib owns the stream");
    }

    public radio.yl3ask.ft8yl.hamlib.HamlibRig hamlibRig() throws IOException {
        HamlibCatSession cat = hamlibCat;
        if (cat == null) throw new IOException("Hamlib CAT session unavailable");
        return cat.rig();
    }

    /** Emit bounded serial-only diagnostics for a CAT failure in a debug build. */
    public void logModeFailureCatTrace() {
        logTrace(hamlibCat, "recent", 0);
    }

    private static void logTrace(HamlibCatSession cat, String operation, long since) {
        if (!radio.yl3ask.ft8yl.BuildConfig.DEBUG || cat == null) return;
        java.util.function.Supplier<String> frozen = cat.captureTrace(since);
        if (frozen == null) return;
        java.util.concurrent.ForkJoinPool.commonPool().execute(() -> {
            String text = frozen.get();
            for (int start = 0, part = 1; start < text.length(); part++) {
                int end = Math.min(start + 3000, text.length());
                if (end < text.length()) end = text.lastIndexOf('\n', end) + 1;
                android.util.Log.w(TAG, "CAT " + operation + " " + since + " part " + part + "\n"
                        + text.substring(start, end));
                start = end;
            }
        });
    }

    public RadioController.Plan prepareHamlibTransmit(long receiveHz, int audioHz) throws IOException {
        PrestageRequest request = new PrestageRequest(handle, receiveHz, audioHz);
        synchronized (preparationLock) {
            return prepareHamlibTransmitSerial(request, false);
        }
    }

    /** Coalesce changes; no request here may key the transmitter. */
    public void prestageHamlibTransmit(long receiveHz, int audioHz) {
        long session = handle;
        if (!active.get() || session == 0) return;
        PrestageRequest request = new PrestageRequest(session, receiveHz, audioHz);
        synchronized (prestageLock) {
            if (!request.state.isCurrent() || request.owner != transmitter.get()) return;
            if (request.matches(pendingPrestage)
                    || (pendingPrestage == null && request.matches(runningPrestage))) return;
            if (pendingPrestage == null && runningPrestage == null && request.matches(preparedFor)
                    && preparedCache.reuse(session, hamlibCat, receiveHz, audioHz,
                            android.os.SystemClock.elapsedRealtime()) != null) return;
            invalidatePreparedTransmit();
            pendingPrestage = request;
            if (drainingPrestage) return;
            drainingPrestage = true;
            schedulePrestage(0);
        }
    }

    // Called with prestageLock held.
    private void schedulePrestage(long delayMillis) {
        try { prestageExecutor.schedule(this::drainPrestage, delayMillis, TimeUnit.MILLISECONDS); }
        catch (RejectedExecutionException ignored) {
            pendingPrestage = null;
            drainingPrestage = false;
        }
    }

    private void drainPrestage() {
        for (;;) {
            PrestageRequest request;
            synchronized (prestageLock) {
                request = pendingPrestage;
                if (request != null && settlingSession == request.session) {
                    long delay = prestageAfterMillis - android.os.SystemClock.elapsedRealtime();
                    if (delay > 0) {
                        schedulePrestage(delay);
                        return;
                    }
                }
                pendingPrestage = null;
                runningPrestage = request;
                if (request == null) { drainingPrestage = false; return; }
            }
            try {
                radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal tx = transmitter.get();
                if (request.state.isCurrent() && request.owner == tx && active.get()
                        && handle == request.session && tx != null && tx.isActivated()
                        && !tx.isTransmitAudioActive())
                    // Off the slot's critical path: also put back radio settings that went missing.
                    synchronized (preparationLock) {
                        prepareHamlibTransmitSerial(request, true);
                    }
            } catch (IOException | RuntimeException error) {
                if (active.get()) {
                    android.util.Log.w(TAG, "Could not pre-stage CAT: " + error.getMessage());
                    logModeFailureCatTrace();
                }
            } finally {
                synchronized (prestageLock) { runningPrestage = null; }
            }
        }
    }

    public boolean receiveCatSettled() {
        synchronized (prestageLock) {
            return settlingSession != handle
                    || android.os.SystemClock.elapsedRealtime() >= prestageAfterMillis;
        }
    }

    public void invalidatePreparedTransmit() { preparedCache.invalidate(); }

    private RadioController.Plan prepareHamlibTransmitSerial(PrestageRequest request, boolean checkSettings)
            throws IOException {
        RadioState state = request.state;
        long receiveHz = request.receiveHz;
        int audioHz = request.audioHz;
        final long session;
        final long generation;
        final HamlibCatSession cat;
        final radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal tx = transmitter.get();
        synchronized (this) {
            session = handle;
            cat = hamlibCat;
            if (!active.get() || session == 0 || cat == null) throw new IOException("Digibrig disconnected");
            // A plan belongs to the transmitter it was prepared for, even if dial and mode still match.
            if (tx == null || request.owner != tx || request.session != session || !state.isCurrent()
                    || !radioSession.sameSession(state) || state.phoneMode || state.band != receiveHz)
                throw new IOException("Radio changed before transmit preparation");
            PreparedTransmitCache.Entry cached = request.matches(preparedFor) ? preparedCache.reuse(
                    session, cat, receiveHz, audioHz, android.os.SystemClock.elapsedRealtime()) : null;
            if (cached != null) return cached.plan;
            preparedCache.invalidate();
            generation = preparedCache.generation();
        }
        long traceStart = System.nanoTime();
        boolean preparedOk = false;
        long start = android.os.SystemClock.elapsedRealtime();
        try {
            radio.yl3ask.ft8yl.hamlib.HamlibRig rig = cat.rig();
            // The settings check and the plan read the same dials and modes: read each once.
            RadioController.Plan plan = rig.coalesceReads(() -> {
                if (!state.isCurrent() || handle != session || transmitter.get() != tx)
                    throw new IOException("Radio changed while waiting for CAT");
                RadioController.Plan pending = unrestored;
                if (pending != null) {
                    rig.controller().restoreDial(pending.state, pending.txDialHz);
                    unrestored = null;
                }
                RadioController.Settings check = settings;
                if (checkSettings && check != null) policy = check.apply(rig);
                if (!state.isCurrent()) throw new IOException("Radio changed during CAT setup");
                return rig.controller().prepare(receiveHz, audioHz, policy);
            });
            if (radio.yl3ask.ft8yl.rigs.BaseRigOperation.checkIsWSPR2(Math.round(plan.rfHz)))
                throw new IOException("Transmit RF is in the WSPR segment");
            synchronized (this) {
                if (!active.get() || handle != session || hamlibCat != cat || transmitter.get() != tx
                        || !state.isCurrent() || !preparedCache.publish(generation, session, cat, receiveHz, audioHz, plan,
                        android.os.SystemClock.elapsedRealtime()))
                    throw new IOException("Digibrig state changed during transmit preparation");
                preparedFor = request;
            }
            preparedOk = true;
            return plan;
        } finally {
            long prepareMs = android.os.SystemClock.elapsedRealtime() - start;
            android.util.Log.i("Digibrig", "Hamlib TX preparation took " + prepareMs + " ms");
            if (!preparedOk || prepareMs > 500) logTrace(cat, preparedOk ? "prepare slow" : "prepare failed", traceStart);
        }
    }

    /** A slot was skipped before keying because its audio offset became stale. */
    /** The slot's keying window passed (late start or wrong sequence): skip it, keep TX enabled. */
    public static final class SlotMissedException extends IOException {
        private static final long serialVersionUID = 1L;
        public SlotMissedException() { super("Transmit slot is no longer safe; wait for the next slot"); }
    }

    public static final class OffsetChangedException extends IOException {
        private static final long serialVersionUID = 1L;
        public OffsetChangedException() { super("Transmit audio offset changed before keying"); }
    }

    /** Per-transmission diagnostics. No logging or path query on the control thread. */
    private static final class TxPathTrace {
        private final long session;
        private long[] baseline;
        private long lastSend, maxGap, minRtt = Long.MAX_VALUE, maxRtt, minWindow = Long.MAX_VALUE;
        private int frame, gapFrame, lossFrame = -1;
        private long largestLossStep, lastLost;

        TxPathTrace(long session) {
            this.session = session;
        }

        void beforeSend() {
            long now = System.nanoTime();
            if (frame > 0 && now - lastSend > maxGap) {
                maxGap = now - lastSend;
                gapFrame = frame;
            }
            lastSend = now;
            if (frame % 10 == 0) sample();
            frame++;
        }

        private long[] sample() {
            try {
                long[] path = DigibrigNative.pathStats(session);
                if (baseline == null) {
                    baseline = path;
                    lastLost = path[3];
                }
                minRtt = Math.min(minRtt, path[0]);
                maxRtt = Math.max(maxRtt, path[0]);
                minWindow = Math.min(minWindow, path[1]);
                if (path[3] - lastLost > largestLossStep) {
                    largestLossStep = path[3] - lastLost;
                    lossFrame = frame;
                }
                lastLost = path[3];
                return path;
            } catch (IOException unavailable) {
                return null;
            }
        }

        String summary() {
            if (baseline == null) return "";
            long[] end = sample();
            if (end == null) return " QUIC stats unavailable";
            return " max_submit_gap_ms=" + maxGap / 1_000_000.0 + " before_frame=" + gapFrame
                    + " srtt_us=" + minRtt + ".." + maxRtt + " min_cwnd_bytes=" + minWindow
                    + " packets=" + (end[2] - baseline[2]) + " declared_lost=" + (end[3] - baseline[3])
                    + " congestion_events=" + (end[4] - baseline[4])
                    + " largest_loss_step=" + largestLossStep + " sampled_at_frame=" + lossFrame;
        }
    }

    public void transmitHamlib(float[] samples, float gain, int pttDelayMillis, int transmitDelay,
                               RadioController.Plan plan, java.util.function.IntConsumer progress,
                               HamlibCatSession.LeaseGate leaseGate) throws IOException {
        final RadioState state;
        final radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal owner;
        final long session;
        final HamlibCatSession cat;
        final PreparedTransmitCache.Entry prepared;
        final long keyGeneration;
        synchronized (this) {
            session = handle;
            cat = hamlibCat;
            PrestageRequest request = preparedFor;
            if (request == null) throw new IOException("Missing Digibrig transmit preparation");
            state = request.state;
            owner = request.owner;
            prepared = preparedCache.take(session, cat, plan, android.os.SystemClock.elapsedRealtime());
            keyGeneration = preparedCache.generation();
            if (!active.get() || session == 0 || cat == null || prepared == null
                    || !state.isCurrent() || state.band != plan.state.rxHz || owner != transmitter.get())
                throw new IOException("Digibrig transmit preparation is no longer valid");
        }
        radio.yl3ask.ft8yl.hamlib.HamlibRig rig = cat.rig();
        synchronized (rig) {
            int previous = android.os.Process.getThreadPriority(android.os.Process.myTid());
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
                TxPathTrace trace = new TxPathTrace(session);
                TransmitAudio.send(samples, gain, pttDelayMillis, new TransmitAudio.Sink() {
                    private RadioController.Attempt attempt;
                    private int sentSamples;
                    private static final int PREFIX_FRAMES = 200; // wire::TX_PREFIX_FRAMES: 2 s covers a stall right after GO
                    private boolean staged;
                    private long stagedAt, slotMillis;
                    private final long playbackMillis = ((samples.length + 479L) / 480) * 10
                            + TransmitAudio.DRAIN_NANOS / 1_000_000;
                    private radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal stagedTx;

                    @Override public boolean hasWatchdog() throws IOException {
                        return active.get() && handle == session && DigibrigNative.supportsCatPtt(session);
                    }
                    @Override public long leadMillis() throws IOException {
                        return DigibrigNative.txLeadMillis(session);
                    }
                    @Override public void key() throws IOException {
                        radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal tx = transmitter.get();
                        boolean ft4 = state.isFT4;
                        long slot = ft4 ? 7500L : 15000L;
                        if (!active.get() || handle != session || hamlibCat != cat
                                || !preparedCache.isCurrent(keyGeneration) || Thread.currentThread().isInterrupted()
                                || !state.isCurrent() || tx != owner || tx == null || !tx.isActivated() || !tx.isTransmitting())
                            throw new IOException("Transmit slot is no longer safe; wait for the next slot");
                        if (UtcTimer.sequential(UtcTimer.getSystemTime(), state.isFT4) != tx.sequential)
                            throw new SlotMissedException();
                        // Overlap inactive PCM delivery with the existing CAT checks.
                        // GO is sent only after keyWithLease and the radio's PTT delay.
                        if (samples.length < PREFIX_FRAMES * TransmitAudio.FRAME_SAMPLES
                                || pttDelayMillis >= 2500 || leadMillis() < PREFIX_FRAMES * 10)
                            throw new IOException("Cannot stage audio with these transmit settings");
                        byte[] prefix = new byte[PREFIX_FRAMES * TransmitAudio.FRAME_SAMPLES * 2];
                        for (int i = 0; i < PREFIX_FRAMES; i++) {
                            byte[] frame = TransmitAudio.frame(samples, i * TransmitAudio.FRAME_SAMPLES, gain);
                            System.arraycopy(frame, 0, prefix, i * frame.length, frame.length);
                        }
                        trace.sample();
                        stagedAt = System.nanoTime();
                        stagedTx = tx;
                        slotMillis = slot;
                        DigibrigNative.stageAudio(session, prefix);
                        staged = true;
                        long verifyStart = System.nanoTime();
                        try {
                            attempt = rig.controller().begin(prepared.plan);
                        } catch (RadioController.DialUncertainException uncertain) {
                            unrestored = uncertain.plan;
                            throw uncertain;
                        } finally {
                            long verifyMs = (System.nanoTime() - verifyStart) / 1_000_000;
                            android.util.Log.i("Digibrig", "Hamlib TX verification took " + verifyMs + " ms");
                            if (attempt == null || verifyMs > 500)
                                logTrace(cat, attempt == null ? "verify failed" : "verify slow", verifyStart);
                        }
                        // The router keeps staged audio for 1500 ms (confirm_prefix). A slow CAT check
                        // costs this slot, not the transmitter.
                        if ((System.nanoTime() - stagedAt) / 1_000_000 >= 1500) throw new SlotMissedException();
                        DigibrigNative.confirmPrefix(session);
                        android.util.Log.i(TAG, "TX prefix confirmed after "
                                + (System.nanoTime() - stagedAt) / 1_000_000 + " ms");
                        long wait = TxSlotTiming.waitBeforeKey(radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime(), slot,
                                transmitDelay, pttDelayMillis);
                        if (wait > 1900) throw new IOException("Configured transmit delay is too long for this slot");
                        try { if (wait > 0) Thread.sleep(wait); }
                        catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Transmission cancelled", interrupted);
                        }
                        // No re-read here: begin() just verified the route and we hold the rig lock;
                        // a full read costs 8-10 CAT round trips and would key late in the slot.
                        cat.keyWithLease(() -> {
                            long elapsed = Math.floorMod(radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime(), slot);
                            android.util.Log.i("Digibrig", "Hamlib PTT check at slot offset " + elapsed + " ms");
                            if (!active.get() || handle != session || hamlibCat != cat
                                    || !preparedCache.isCurrent(keyGeneration)
                                    || Thread.currentThread().isInterrupted() || tx == null || !tx.isActivated()
                                    || !tx.isTransmitting()
                                    || transmitter.get() != tx
                                    || !state.isCurrent())
                                throw new IOException("Transmit slot is no longer safe; wait for the next slot");
                            if ((System.nanoTime() - stagedAt) / 1_000_000 + pttDelayMillis >= 2500
                                    || elapsed + pttDelayMillis + playbackMillis > slot
                                    || UtcTimer.sequential(UtcTimer.getSystemTime(), state.isFT4) != tx.sequential || elapsed > 1900)
                                throw new SlotMissedException();
                            if (!tx.matchesTxAudioOffset(prepared.audioHz))
                                throw new OffsetChangedException();
                            tx.keyed();
                        }, leaseGate);
                        android.util.Log.i("Digibrig", "Hamlib acknowledged CAT PTT on");
                    }
                    @Override public int activatePrefix() throws IOException {
                        if (!active.get() || handle != session || Thread.currentThread().isInterrupted()
                                || !state.isCurrent() || transmitter.get() != stagedTx
                                || !stagedTx.isActivated() || !stagedTx.isTransmitting())
                            throw new IOException("Transmission cancelled before playback");
                        long elapsed = Math.floorMod(radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime(), slotMillis);
                        if (elapsed + playbackMillis > slotMillis
                                || UtcTimer.sequential(UtcTimer.getSystemTime(), state.isFT4) != stagedTx.sequential)
                            throw new SlotMissedException();
                        DigibrigNative.activateAudio(session);
                        staged = false;
                        sentSamples = PREFIX_FRAMES * TransmitAudio.FRAME_SAMPLES;
                        trace.frame = PREFIX_FRAMES;
                        trace.lastSend = System.nanoTime();
                        return PREFIX_FRAMES;
                    }
                    @Override public void send(byte[] pcm) throws IOException {
                        if (!active.get() || handle != session) throw new IOException("Digibrig disconnected");
                        if (!state.isCurrent() || owner != transmitter.get()) throw new IOException("Radio changed during playback");
                        trace.beforeSend();
                        DigibrigNative.sendAudio(session, pcm);
                        sentSamples = Math.min(samples.length, sentSamples + pcm.length / 2);
                        progress.accept((int) (100L * sentSamples / samples.length));
                    }
                    @Override public void unkey() throws IOException {
                        boolean temporaryDial = attempt != null && prepared.plan.txDialHz != prepared.plan.state.txHz;
                        try {
                            cat.releasePtt();
                        } catch (IOException error) {
                            if (temporaryDial) unrestored = prepared.plan;
                            throw error;
                        } finally {
                            if (staged) {
                                try { DigibrigNative.discardPendingAudio(session); }
                                catch (IOException error) { android.util.Log.w(TAG, "Staged audio cleanup failed: " + error); }
                            }
                        }
                        long settle = android.os.SystemClock.elapsedRealtime() + CAT_RX_SETTLE_MILLIS;
                        synchronized (prestageLock) {
                            settlingSession = session;
                            prestageAfterMillis = settle;
                        }
                        if (temporaryDial) {
                            boolean interrupted = Thread.interrupted();
                            try {
                                long remaining;
                                while ((remaining = settle - android.os.SystemClock.elapsedRealtime()) > 0) {
                                    try { Thread.sleep(remaining); }
                                    catch (InterruptedException stopped) { interrupted = true; }
                                }
                                if (!active.get() || handle != session) unrestored = prepared.plan;
                                else try { attempt.close(); }
                                catch (IOException error) { unrestored = prepared.plan; throw error; }
                            } finally {
                                if (interrupted) Thread.currentThread().interrupt();
                            }
                        }
                    }
                }, (frames, wake, convert, send) -> android.util.Log.i("Digibrig",
                        "TX timing frames=" + frames + " max_wake_ms=" + wake / 1_000_000.0
                                + " max_convert_ms=" + convert / 1_000_000.0
                                + " max_send_ms=" + send / 1_000_000.0 + trace.summary()));
            } finally { android.os.Process.setThreadPriority(previous); }
        }
    }

    @Override public void disconnect() {
        if (!active.compareAndSet(true, false)) return;
        long closing;
        HamlibCatSession cat;
        synchronized (this) {
            closing = handle;
            handle = 0;
            cat = hamlibCat;
            hamlibCat = null;
            invalidatePreparedTransmit();
            if (onSessionLost != null) onSessionLost.run();
            notifyAll();
        }
        playout.shutdownNow();
        prestageExecutor.shutdownNow();
        // Stop the CAT session first: its PTT release needs the transport still open.
        if (cat != null) try { cat.close(); } catch (IOException ignored) { }
        if (closing != 0) {
            try { DigibrigNative.close(closing); } catch (IOException ignored) { }
        }
        getOnConnectorStateChanged().onDisconnected();
    }

    private void failSession(long session, Exception error) {
        HamlibCatSession cat;
        synchronized (this) {
            if (!active.get() || session == 0 || handle != session) return;
            handle = 0;
            cat = hamlibCat;
            hamlibCat = null;
            invalidatePreparedTransmit();
            if (onSessionLost != null) onSessionLost.run();
            getOnConnectorStateChanged().onDisconnected();
            notifyAll();
        }
        android.util.Log.w(TAG, "Digibrig disconnected; reconnecting: " + error.getMessage());
        if (cat != null) try { cat.close(); } catch (IOException ignored) { }
        try { DigibrigNative.close(session); } catch (IOException ignored) { }
    }
}
