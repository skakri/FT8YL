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
    private final String modelName;
    private volatile boolean modeReady;
    private final Object modeLock = new Object();
    private boolean disconnected;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter;
    public HamlibDigibrigRig(int address, String modelName,
                             java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter) {
        this.modelName = modelName;
        this.transmitter = transmitter;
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
            radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal tx = transmitter.get();
            if (tx != null && tx.isTransmitAudioActive()) return;
            DigibrigConnector current = connector();
            if (!current.receiveCatSettled()) return;
            radio.yl3ask.ft8yl.hamlib.HamlibRig rig = current.hamlibRig();
            long hz;
            synchronized (rig) {
                if (current != getConnector() || !isConnected() || !modeReady || isPttOn()
                        || !current.receiveCatSettled() || current.hamlibRig() != rig) return;
                hz = rig.getFrequency();
            }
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
    public void readInitialState() {
        synchronized (modeLock) {
            if (disconnected) return;
            modeReady = true;
            worker.execute(this::poll);
        }
    }

    @Override public void onReceiveData(byte[] data) { /* CAT is consumed by Hamlib. */ }
    @Override public void readFreqFromRig() { worker.execute(this::poll); }
    @Override public String getName() { return modelName; }
    @Override public void onDisconnecting() {
        synchronized (modeLock) {
            disconnected = true;
            modeReady = false;
            worker.shutdownNow();
        }
    }
}
