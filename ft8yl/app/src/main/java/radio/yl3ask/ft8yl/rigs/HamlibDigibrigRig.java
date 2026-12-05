package radio.yl3ask.ft8yl.rigs;

import android.util.Log;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Hamlib owns all CAT operations for the selected Digibrig-connected radio. */
public final class HamlibDigibrigRig extends BaseRig {
    private static final String TAG = "HamlibDigibrigRig";
    private final boolean digital;
    private final String modelName;
    private volatile boolean modeReady;
    private final Object modeLock = new Object();
    private long modeGeneration;
    private boolean disconnected;
    private Long pendingBand;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    public HamlibDigibrigRig(int address, boolean digital, String modelName) {
        this.digital = digital;
        this.modelName = modelName;
        setCivAddress(address);
        worker.scheduleWithFixedDelay(this::poll, 2, 2, TimeUnit.SECONDS);
    }
    private DigibrigConnector connector() throws IOException {
        if (!(getConnector() instanceof DigibrigConnector)) throw new IOException("Digibrig unavailable");
        return (DigibrigConnector)getConnector();
    }
    private void poll() {
        try {
            if (!isConnected() || isPttOn() || !modeReady) return;
            if (radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal != null
                    && radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.isTransmitAudioActive()) return;
            long hz = connector().hamlibRig().getFrequency();
            if (hz > 0 && hz != getFreq()) setFreq(hz);
        } catch (IOException | RuntimeException error) { Log.w(TAG, "CAT polling failed", error); }
    }
    @Override public boolean isConnected() { return getConnector() != null && getConnector().isConnected(); }
    public boolean isModeReady() { return modeReady; }
    public interface ReadyOperation { void run() throws IOException; }
    /** Hold only through final safety checks and the router's key request. */
    public void runIfModeReady(ReadyOperation operation) throws IOException {
        synchronized (modeLock) {
            if (disconnected || !modeReady) throw new IOException("Radio mode is not ready");
            operation.run();
        }
    }
    @Override public void setUsbModeToRig() {
        synchronized (modeLock) {
            if (disconnected || pendingBand != null) return;
            final long generation = ++modeGeneration;
            modeReady = false;
            try { connector().invalidatePreparedTransmit(); }
            catch (IOException ignored) { }
            worker.execute(() -> {
                synchronized (modeLock) {
                    if (disconnected || generation != modeGeneration) return;
                }
                try {
                    connector().invalidatePreparedTransmit();
                    connector().hamlibRig().setUsbMode(digital);
                    synchronized (modeLock) {
                        if (disconnected || generation != modeGeneration) return;
                        connector().invalidatePreparedTransmit();
                        modeReady = true;
                        if (radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal != null)
                            radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.prestageDigibrig();
                    }
                } catch (IOException | RuntimeException error) {
                    synchronized (modeLock) {
                        if (disconnected || generation != modeGeneration) return;
                        modeReady = false;
                        Log.e(TAG, "Setting USB mode failed", error);
                        if (getConnector() instanceof DigibrigConnector)
                            ((DigibrigConnector) getConnector()).logModeFailureCatTrace();
                        if (radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal != null)
                            radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.setActivated(false);
                        if (getOnRigStateChanged() != null)
                            getOnRigStateChanged().onRunError("Setting radio mode failed: " + error.getMessage());
                    }
                }
            });
        }
    }
    /** Configure the latest requested band and its mode as one serialized CAT operation. */
    public void configureBand(long hz) {
        if (hz <= 0) throw new IllegalArgumentException("Invalid radio frequency");
        synchronized (modeLock) {
            if (disconnected || (pendingBand != null && pendingBand == hz)) return;
            final long generation = ++modeGeneration;
            pendingBand = hz;
            modeReady = false;
            try { connector().invalidatePreparedTransmit(); }
            catch (IOException ignored) { }
            worker.execute(() -> {
                synchronized (modeLock) {
                    if (disconnected || generation != modeGeneration) return;
                }
                try {
                    DigibrigConnector connection = connector();
                    connection.invalidatePreparedTransmit();
                    radio.yl3ask.ft8yl.hamlib.HamlibRig rig = connection.hamlibRig();
                    synchronized (rig) {
                        boolean split = rig.getSplit();
                        boolean splitNeedsRestore = split;
                        try {
                            rig.setFrequency(hz);
                            if (rig.getFrequency() != hz)
                                throw new IOException("Radio receive frequency did not match");
                            if (split) {
                                rig.enableSplit();
                                splitNeedsRestore = false;
                            }
                            // Band changes can recall a different radio mode.
                            rig.setUsbMode(digital);
                            if (rig.getFrequency() != hz) {
                                // WSJT-X reapplies frequency and mode when one changes the other.
                                rig.setFrequency(hz);
                                rig.setUsbMode(digital);
                                if (rig.getFrequency() != hz)
                                    throw new IOException("Radio frequency changed while setting mode");
                            }
                            if (split)
                                new radio.yl3ask.ft8yl.hamlib.SplitController(rig)
                                        .prepare(hz, Math.round(radio.yl3ask.ft8yl.GeneralVariables.getBaseFrequency()));
                        } catch (IOException | RuntimeException error) {
                            if (splitNeedsRestore) {
                                try { rig.enableSplit(); }
                                catch (IOException | RuntimeException restoreError) { error.addSuppressed(restoreError); }
                            }
                            throw error;
                        }
                    }
                    synchronized (modeLock) {
                        if (disconnected || generation != modeGeneration) return;
                        setFreq(hz);
                        if (disconnected || generation != modeGeneration) return;
                        connector().invalidatePreparedTransmit();
                        modeReady = true;
                        pendingBand = null;
                        if (radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal != null)
                            radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.prestageDigibrig();
                    }
                } catch (IOException | RuntimeException error) {
                    synchronized (modeLock) {
                        if (disconnected || generation != modeGeneration) return;
                        pendingBand = null;
                        modeReady = false;
                        Log.e(TAG, "Configuring radio band failed", error);
                        if (getConnector() instanceof DigibrigConnector)
                            ((DigibrigConnector) getConnector()).logModeFailureCatTrace();
                        if (radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal != null)
                            radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.setActivated(false);
                        if (getOnRigStateChanged() != null)
                            getOnRigStateChanged().onRunError("Setting radio band failed: " + error.getMessage());
                    }
                }
            });
        }
    }
    @Override public void setFreqToRig() { configureBand(getFreq()); }
    @Override public void onReceiveData(byte[] data) { /* CAT is consumed by Hamlib. */ }
    @Override public void readFreqFromRig() { worker.execute(this::poll); }
    @Override public String getName() { return modelName; }
    @Override public void onDisconnecting() {
        synchronized (modeLock) {
            disconnected = true;
            modeGeneration++;
            pendingBand = null;
            modeReady = false;
            worker.shutdownNow();
        }
    }
}
