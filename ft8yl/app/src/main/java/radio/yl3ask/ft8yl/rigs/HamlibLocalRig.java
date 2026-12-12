package radio.yl3ask.ft8yl.rigs;

import android.util.Log;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;
import radio.yl3ask.ft8yl.connector.CableConnector;
import radio.yl3ask.ft8yl.connector.HardwarePttLine;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.hamlib.ConnectorHamlibSession;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;

/** Owns the Hamlib session and CAT stream for a local serial transport. */
public final class HamlibLocalRig extends BaseRig {
    private static final String TAG = "HamlibLocalRig";
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong generation = new AtomicLong();
    private final int model;
    private final int address;
    private final boolean digital;
    private final String name;
    private final OnRigStateChanged observer;
    private final Consumer<HamlibLocalRig> ready;
    private final Consumer<HamlibLocalRig> connectionLost;
    private volatile ConnectorHamlibSession session;
    private volatile HardwarePttLine hardwarePtt;
    private volatile Prepared prepared;

    private volatile RadioController.Policy policy = RadioController.Policy.FIXED_DIAL;
    private RadioController.Attempt transmitAttempt;
    /** A temporary TX dial whose restore failed; retried before the next preparation. */
    private volatile RadioController.Plan unrestored;

    public void setTxPolicy(RadioController.Policy value) {
        policy = value;
        prepared = null;
    }

    private static final class Prepared {
        final ConnectorHamlibSession session;
        final RadioController.Plan plan;
        Prepared(ConnectorHamlibSession session, RadioController.Plan plan) {
            this.session = session;
            this.plan = plan;
        }
    }

    public HamlibLocalRig(int model, int address, boolean digital, String name,
                          int controlMode, OnRigStateChanged observer, Consumer<HamlibLocalRig> ready,
                          Consumer<HamlibLocalRig> connectionLost) {
        if (observer == null || ready == null || connectionLost == null) throw new IllegalArgumentException();
        this.model = model;
        this.address = address;
        this.digital = digital;
        this.name = name;
        this.observer = observer;
        this.ready = ready;
        this.connectionLost = connectionLost;
        setCivAddress(address);
        setControlMode(controlMode);
        setOnRigStateChanged(observer);
        worker.scheduleWithFixedDelay(this::poll, 2, 2, TimeUnit.SECONDS);
    }

    public void attachTransport(BaseRigConnector transport) {
        if (transport == null || getConnector() != null) throw new IllegalStateException("CAT transport already attached");
        attachExclusiveConnector(transport);
        transport.setOnRigStateChanged(new OnRigStateChanged() {
            @Override public void onConnected() {
                long connection = generation.incrementAndGet();
                try { if (!closed.get()) worker.execute(() -> open(connection)); }
                catch (RejectedExecutionException ignored) { /* Connection was closed. */ }
            }
            @Override public void onDisconnected() { lost(generation.get(), "CAT transport disconnected"); }
            @Override public void onRunError(String error) { lost(generation.get(), error); }
            @Override public void onPttChanged(boolean on) { observer.onPttChanged(on); }
            @Override public void onFreqChanged(long hz) { observer.onFreqChanged(hz); }
        });
    }

    private void open(long connection) {
        ConnectorHamlibSession opened = null;
        HardwarePttLine ptt = null;
        try {
            if (closed.get() || generation.get() != connection || !getConnector().isConnected()) return;
            opened = ConnectorHamlibSession.open(getConnector(), model, address,
                    error -> lost(connection, error.getMessage()));
            if (getControlMode() == ControlMode.RTS || getControlMode() == ControlMode.DTR) {
                if (!(getConnector() instanceof CableConnector)) throw new IOException("RTS/DTR PTT requires a USB connection");
                ptt = ((CableConnector) getConnector()).acquireHardwarePtt();
            }
            synchronized (this) {
                if (closed.get() || generation.get() != connection || !getConnector().isConnected())
                    throw new IOException("CAT connection closed while opening");
                session = opened;
                hardwarePtt = ptt;
                opened = null;
                ptt = null;
            }
            observer.onConnected();
            ready.accept(this);
        } catch (IOException | RuntimeException error) {
            if (!closed.get() && generation.get() == connection) observer.onRunError(error.getMessage());
        } finally {
            if (ptt != null) try { ptt.close(); } catch (IOException error) { Log.e(TAG, "PTT release failed", error); }
            if (opened != null) try { opened.close(); } catch (IOException error) { Log.e(TAG, "CAT close failed", error); }
        }
    }

    private void lost(long connection, String error) {
        if (closed.get() || !generation.compareAndSet(connection, connection + 1)) return;
        ConnectorHamlibSession old;
        HardwarePttLine oldPtt;
        synchronized (this) { old = session; session = null; oldPtt = hardwarePtt; hardwarePtt = null; prepared = null; }
        if (oldPtt != null) try { oldPtt.close(); } catch (IOException release) { Log.e(TAG, "PTT release failed", release); }
        if (old != null) try { old.close(); } catch (IOException close) { Log.e(TAG, "CAT close failed", close); }
        connectionLost.accept(this);
        observer.onRunError(error);
    }

    public HamlibRig rig() throws IOException {
        ConnectorHamlibSession current = session;
        if (closed.get() || current == null) throw new IOException("Hamlib CAT session unavailable");
        return current.rig();
    }
    private void poll() {
        try {
            if (!isConnected() || isPttOn()) return;
            long hz = rig().getFrequency();
            if (hz > 0 && hz != getFreq()) setFreq(hz);
        } catch (IOException error) { Log.w(TAG, "CAT polling failed", error); }
    }
    @Override public boolean isConnected() { return !closed.get() && session != null && getConnector() != null && getConnector().isConnected(); }
    @Override public void setUsbModeToRig() {
        prepared = null;
        worker.execute(() -> { try { HamlibRig rig = rig(); synchronized (rig) {
                if (isPttOn()) throw new IOException("Cannot change radio mode during transmit");
                prepared = null; rig.setUsbMode(digital);
            } }
            catch (IOException error) { observer.onRunError(error.getMessage()); } });
    }
    @Override public void setFreqToRig() {
        prepared = null;
        long hz = getFreq();
        worker.execute(() -> { try { HamlibRig rig = rig(); synchronized (rig) {
                if (isPttOn()) throw new IOException("Cannot change radio frequency during transmit");
                prepared = null; rig.setFrequency(hz);
            } }
            catch (IOException error) { observer.onRunError(error.getMessage()); } });
    }

    /** Prepare and verify the split dial before a local sound-card transmission. */
    public RadioController.Plan prepareForTransmit(long receiveHz, float audioHz) throws IOException {
        prepared = null;
        ConnectorHamlibSession current = session;
        if (closed.get() || current == null) throw new IOException("Hamlib CAT session unavailable");
        HamlibRig rig = current.rig();
        synchronized (rig) {
            RadioController.Plan pending = unrestored;
            if (pending != null) {
                rig.controller().restoreDial(pending.state, pending.txDialHz);
                unrestored = null;
            }
            RadioController.Plan plan = rig.controller().prepare(receiveHz, audioHz, policy);
            if (BaseRigOperation.checkIsWSPR2(Math.round(plan.rfHz)))
                throw new IOException("Transmit RF is in the WSPR segment");
            synchronized (this) {
                if (closed.get() || session != current) throw new IOException("CAT session changed during preparation");
                prepared = new Prepared(current, plan);
            }
            return plan;
        }
    }
    /** How the radio was last keyed: switching the control mode mid-transmit must not change how it unkeys. */
    private volatile Integer keyedWith;

    @Override public void setPTT(boolean on) {
        try {
            HardwarePttLine ptt = hardwarePtt;
            Integer keyed = keyedWith;
            int mode = on || keyed == null ? getControlMode() : keyed;
            if (!on && mode != ControlMode.CAT) {
                // Drop RTS/DTR before touching CAT: a dead or busy session must not keep the radio keyed.
                prepared = null;
                if (ptt == null) throw new IOException("PTT control is unavailable");
                ptt.setKeyed(false);
                keyedWith = null;
                super.setPTT(false);
                try { HamlibRig rig = rig(); synchronized (rig) { restoreTransmitDial(); } }
                catch (IOException restoreError) {
                    RadioController.Attempt orphan = transmitAttempt;
                    transmitAttempt = null;
                    if (orphan != null) unrestored = orphan.plan();
                    observer.onRunError(restoreError.getMessage());
                }
                return;
            }
            HamlibRig rig = rig();
            synchronized (rig) {
                if (on) {
                    // Until a release is confirmed the radio may still be keyed: do not key again.
                    if (keyedWith != null) throw new IOException("The last PTT release was not confirmed; not keying again");
                    Prepared candidate = prepared;
                    prepared = null;
                    if (candidate == null || closed.get() || session != candidate.session
                            || candidate.plan.policy != policy)
                        throw new IOException("Transmit frequency has not been prepared");
                    // Only a dial we wrote and could not put back is ours to restore later.
                    try { transmitAttempt = rig.controller().begin(candidate.plan); }
                    catch (RadioController.DialUncertainException uncertain) { unrestored = uncertain.plan; throw uncertain; }
                    try {
                        keyedWith = mode;
                        key(rig, ptt, mode, true);
                        super.setPTT(true);
                    } catch (IOException | RuntimeException error) {
                        try { key(rig, ptt, mode, false); keyedWith = null; }
                        catch (IOException releaseError) { error.addSuppressed(releaseError); }
                        try { restoreTransmitDial(); }
                        catch (IOException restoreError) { error.addSuppressed(restoreError); }
                        throw error;
                    }
                } else {
                    prepared = null;
                    key(rig, ptt, mode, false);
                    keyedWith = null;
                    super.setPTT(false);
                    restoreTransmitDial();
                }
            }
        } catch (IOException error) {
            observer.onRunError(error.getMessage());
            throw new IllegalStateException("Could not change PTT", error);
        }
    }
    private void key(HamlibRig rig, HardwarePttLine ptt, int mode, boolean on) throws IOException {
        if (mode == ControlMode.CAT) rig.setDirectPtt(on);
        else if (ptt != null) ptt.setKeyed(on);
        else throw new IOException("PTT control is unavailable");
    }

    private void restoreTransmitDial() throws IOException {
        RadioController.Attempt attempt = transmitAttempt;
        transmitAttempt = null;
        if (attempt == null) return;
        try { attempt.close(); }
        catch (IOException error) { unrestored = attempt.plan(); throw error; }
    }

    @Override public void onReceiveData(byte[] data) { }
    @Override public void readFreqFromRig() { worker.execute(this::poll); }
    @Override public String getName() { return name; }
    @Override public void onDisconnecting() {
        if (!closed.compareAndSet(false, true)) return;
        generation.incrementAndGet();
        worker.shutdownNow();
        ConnectorHamlibSession old;
        HardwarePttLine oldPtt;
        synchronized (this) { old = session; session = null; oldPtt = hardwarePtt; hardwarePtt = null; prepared = null; }
        // While the session is still open: unkey first, then put back a temporary TX dial.
        if (old != null) {
            try {
                HamlibRig rig = old.rig();
                synchronized (rig) {
                    Integer keyed = keyedWith;
                    if (keyed != null) {
                        key(rig, oldPtt, keyed, false);
                        keyedWith = null;
                    }
                    restoreTransmitDial();
                }
            } catch (IOException | RuntimeException error) {
                Log.e(TAG, "Could not unkey or restore the TX dial while disconnecting", error);
            }
        }
        if (oldPtt != null) try { oldPtt.close(); } catch (IOException error) { Log.e(TAG, "PTT release failed", error); }
        if (old != null) try { old.close(); } catch (IOException error) { Log.e(TAG, "CAT close failed", error); }
    }
}
