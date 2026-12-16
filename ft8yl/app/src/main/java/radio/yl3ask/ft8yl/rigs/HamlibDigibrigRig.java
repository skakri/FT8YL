package radio.yl3ask.ft8yl.rigs;

import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import java.io.IOException;

/** Hamlib owns all CAT operations for the selected Digibrig-connected radio. */
public final class HamlibDigibrigRig extends HamlibRadio implements DigibrigLink {
    private final String modelName;
    private volatile boolean modeReady;
    private final Object modeLock = new Object();
    private boolean disconnected;
    private final java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter;
    public HamlibDigibrigRig(int address, String modelName,
                             java.util.function.Supplier<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> transmitter) {
        this.modelName = modelName;
        this.transmitter = transmitter;
        setCivAddress(address);
        startPolling();
    }
    @Override public DigibrigLink digibrig() { return this; }

    private DigibrigConnector transport() {
        radio.yl3ask.ft8yl.connector.BaseRigConnector link = getConnector();
        return link instanceof DigibrigConnector ? (DigibrigConnector) link : null;
    }

    @Override public DigibrigConnector connector() throws IOException {
        DigibrigConnector current = transport();
        if (current == null) throw new IOException("Digibrig unavailable");
        return current;
    }

    @Override public HamlibRig hamlib() throws IOException { return connector().hamlibRig(); }
    @Override public boolean catSettled() {
        DigibrigConnector current = transport();
        return current != null && current.receiveCatSettled();
    }
    @Override public void invalidatePreparedTransmit() { transport().invalidatePreparedTransmit(); }
    @Override public RadioController.Policy txPolicy() { return transport().txPolicy(); }
    @Override public void setTxPolicy(RadioController.Policy policy) { transport().setTxPolicy(policy); }
    @Override public void logCatTrace() {
        DigibrigConnector current = transport();
        if (current != null) current.logModeFailureCatTrace();
    }

    @Override boolean canPoll() {
        if (!modeReady || !super.canPoll()) return false;
        radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal tx = transmitter.get();
        return tx == null || !tx.isTransmitAudioActive();
    }

    @Override public RadioController.Plan prepareForTransmit(long receiveHz, float audioHz) throws IOException {
        if (!modeReady) throw new IOException("Radio mode is not ready");
        return connector().prepareHamlibTransmit(receiveHz, Math.round(audioHz));
    }

    @Override public boolean isConnected() { return getConnector() != null && getConnector().isConnected(); }
    @Override public boolean isModeReady() { return modeReady; }
    /** Hold only through final safety checks and the router's key request. */
    @Override public void runIfModeReady(ReadyOperation operation) throws IOException {
        synchronized (modeLock) {
            if (disconnected || !modeReady) throw new IOException("Radio mode is not ready");
            operation.run();
        }
    }
    @Override public void readInitialState() {
        synchronized (modeLock) {
            if (disconnected) return;
            modeReady = true;
            readFreqFromRig();
        }
    }

    @Override public String getName() { return modelName; }
    @Override public void onDisconnecting() {
        synchronized (modeLock) {
            disconnected = true;
            modeReady = false;
            worker.shutdownNow();
        }
    }
}
