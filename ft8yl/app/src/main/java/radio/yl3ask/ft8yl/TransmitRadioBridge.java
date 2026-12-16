package radio.yl3ask.ft8yl;

import radio.yl3ask.ft8yl.settings.Settings;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import android.util.Log;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.ft8transmit.OnDoTransmitted;
import radio.yl3ask.ft8yl.radio.RadioController;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.rigs.HamlibDigibrigRig;
import radio.yl3ask.ft8yl.rigs.HamlibLocalRig;
import radio.yl3ask.ft8yl.ui.ToastMessage;

/**
 * The transmitter's link to the radio: keys and releases PTT in order on its own thread, moves
 * Bluetooth SCO out of the way of the transmit audio, and delivers network and Digibrig audio.
 */
final class TransmitRadioBridge implements OnDoTransmitted {
    private static final String TAG = "TransmitRadioBridge";

    interface Host {
        BaseRig rig();
        int controlMode();
        /** Whether this message may still be keyed now: transmit on, in its slot, before the latest start. */
        boolean mayKey(Ft8Message message);
        /** Milliseconds left to key in this slot, or -1 without a transmitter. */
        long msUntilLatestStart();
        /** Transmit is unsafe to continue: turn it off. */
        void stopTransmitting();
        /** Throws until the radio panel has confirmed this rig's VFO route. */
        void requireValidated(BaseRig rig) throws IOException;
        void startSco();
        void stopSco();
        /** Route audio through the Bluetooth call channel while transmitting. */
        void communicationMode(boolean on);
    }

    private final Host host;
    /** Key and release in order; release must outlive the session long enough to unkey. */
    final ExecutorService ptt = Executors.newSingleThreadExecutor();
    // Each job sends a whole waveform. Allow one waiting behind the active sender.
    // Reject excess slots intact so a missing waveform never counts as a successful TX.
    private final ThreadPoolExecutor audio = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), task -> new Thread(task, "network-tx-audio"));
    private volatile Object audioConnection = new Object();
    private volatile BaseRig confirmedNetworkSimplex;

    TransmitRadioBridge(Host host) { this.host = host; }

    /** A network radio may transmit once simplex is confirmed in the radio panel. */
    void confirmNetworkSimplex(BaseRig rig) { confirmedNetworkSimplex = rig; }

    synchronized void forgetNetworkSimplex() {
        confirmedNetworkSimplex = null;
        audioConnection = new Object();
        audio.getQueue().clear();
    }

    synchronized void shutdown() {
        forgetNetworkSimplex();
        audio.shutdownNow();
        ptt.shutdown();
    }

    /** Wait, off the main thread, for a pending release to reach the radio. */
    void awaitRelease(long ms) {
        try {
            if (!ptt.awaitTermination(ms, TimeUnit.MILLISECONDS))
                Log.w(TAG, "Timed out waiting for PTT release during shutdown");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean keyedByApp(int control) {
        return control == ControlMode.CAT || control == ControlMode.RTS || control == ControlMode.DTR;
    }

    private boolean needControlSco() {
        if (preferences().connectMode == ConnectMode.NETWORK) return false;
        if (host.controlMode() != ControlMode.CAT) return true;
        return host.rig() != null;
    }

    @Override
    public void onBeforeTransmit(Ft8Message message, int functionOder) {
        if (preferences().connectMode == ConnectMode.DIGIBRIG || !keyedByApp(host.controlMode())) return;
        BaseRig rig = host.rig();
        if (rig == null) return;
        awaitPtt(ptt.submit(() -> {
            if (host.rig() != rig)
                throw new FT8TransmitSignal.KeySkipped("connection changed before audio setup");
            // btListen keeps the SCO channel so transmit audio reaches the radio over Bluetooth.
            if (needControlSco() && !GeneralVariables.btListen) host.stopSco();
            if (GeneralVariables.btListen) host.communicationMode(true);
            if (preferences().connectMode == ConnectMode.NETWORK
                    && (confirmedNetworkSimplex != rig || rig.getFreq() != message.band))
                throw new IllegalStateException("Radio connection or RX dial changed before transmit");
            // This task can wait behind other CAT work: check again right before keying.
            if (host.rig() != rig || !host.mayKey(message))
                throw new FT8TransmitSignal.KeySkipped("transmission cancelled or slot passed before keying");
            rig.setPTT(true);
        }));
    }

    @Override
    public void onAfterTransmit(Ft8Message message, int functionOder) {
        if (preferences().connectMode == ConnectMode.DIGIBRIG || !keyedByApp(host.controlMode())) return;
        BaseRig rig = host.rig();
        if (rig == null) return;
        Runnable release = () -> {
            // A radio left keyed is the worst outcome: retry at once, then stop transmitting.
            RuntimeException failure = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    rig.setPTT(false);
                    failure = null;
                    break;
                } catch (RuntimeException error) {
                    failure = error;
                    try { Thread.sleep(300); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                }
            }
            if (failure != null) {
                Log.e(TAG, "Could not release radio PTT", failure);
                host.stopTransmitting();
                ToastMessage.show("The radio may still be transmitting: PTT release failed ("
                        + failure.getMessage() + "). Transmit is off; check the radio.");
            }
            // The release belongs to the old radio. The audio route belongs to the current one.
            if (host.rig() != rig) return;
            if (!ptt.isShutdown() && needControlSco() && !GeneralVariables.btListen) host.startSco();
            if (GeneralVariables.btListen) host.communicationMode(false);
        };
        // Closing: run the unkey here rather than drop it.
        try { ptt.execute(release); }
        catch (RejectedExecutionException closing) { release.run(); }
    }

    /** Wait for a PTT task until the slot's latest start; past it the key would be late. */
    private void awaitPtt(Future<?> task) {
        long left = host.msUntilLatestStart();
        long deadline = android.os.SystemClock.elapsedRealtime() + (left < 0 ? 3000 : left + 500);
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    task.get(Math.max(1, deadline - android.os.SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS);
                    return;
                } catch (java.util.concurrent.TimeoutException e) {
                    throw new IllegalStateException("Radio did not key in time; CAT is not answering");
                } catch (InterruptedException e) {
                    interrupted = true;
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof RuntimeException) throw (RuntimeException) cause;
                    if (cause instanceof Error) throw (Error) cause;
                    throw new IllegalStateException(cause);
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    @Override public boolean validatesTransmitRf() {
        return host.rig() instanceof HamlibLocalRig || preferences().connectMode == ConnectMode.DIGIBRIG;
    }

    @Override
    public RadioController.Plan onPrepareLocalTransmit(long receiveHz, float audioHz) throws IOException {
        BaseRig rig = host.rig();
        if (preferences().connectMode == ConnectMode.NETWORK
                && (rig == null || confirmedNetworkSimplex != rig || !rig.isConnected()))
            throw new IOException("Confirm simplex in the radio panel before transmitting");
        if (!(rig instanceof HamlibLocalRig)) return null;
        host.requireValidated(rig);
        awaitPtt(ptt.submit(() -> { })); // a pending unkey clears the prepared plan
        return ((HamlibLocalRig) rig).prepareForTransmit(receiveHz, audioHz);
    }

    private static DigibrigConnector digibrig(BaseRig rig) {
        return rig != null && rig.getConnector() instanceof DigibrigConnector
                ? (DigibrigConnector) rig.getConnector() : null;
    }

    @Override
    public void onPrestageDigibrig(long receiveHz, int audioHz) {
        BaseRig rig = host.rig();
        try { host.requireValidated(rig); } catch (IOException pending) { return; }
        DigibrigConnector connector = digibrig(rig);
        if (rig instanceof HamlibDigibrigRig && ((HamlibDigibrigRig) rig).isModeReady() && connector != null)
            connector.prestageHamlibTransmit(receiveHz, audioHz);
    }

    @Override
    public RadioController.Plan onPrepareDigibrigTransmit(long receiveHz, int audioHz) throws IOException {
        BaseRig rig = host.rig();
        DigibrigConnector connector = digibrig(rig);
        if (connector == null) throw new IOException("Digibrig connection unavailable");
        host.requireValidated(rig);
        if (!(rig instanceof HamlibDigibrigRig)) throw new IOException("Hamlib CAT session unavailable");
        if (!((HamlibDigibrigRig) rig).isModeReady()) throw new IOException("Radio mode is not ready");
        return connector.prepareHamlibTransmit(receiveHz, audioHz);
    }

    @Override
    public void onTransmitDigibrig(float[] samples, Settings slotSettings, RadioController.Plan plan,
                                   IntConsumer progress) throws IOException {
        BaseRig rig = host.rig();
        DigibrigConnector connector = digibrig(rig);
        if (connector == null) throw new IOException("Digibrig connection unavailable");
        if (!(rig instanceof HamlibDigibrigRig)) throw new IOException("Hamlib CAT session unavailable");
        HamlibDigibrigRig selected = (HamlibDigibrigRig) rig;
        connector.transmitHamlib(samples, slotSettings.volume, slotSettings.pttDelay, slotSettings.transmitDelay,
                plan, progress, action -> selected.runIfModeReady(() -> {
                    if (host.rig() != selected || selected.getConnector() != connector)
                        throw new IOException("Radio connection changed");
                    action.check();
                }));
    }

    @Override
    public synchronized void onTransmitByWifi(Ft8Message message, AudioDelivery delivery) {
        BaseRig rig = host.rig();
        if (preferences().connectMode != ConnectMode.NETWORK || rig == null || !rig.isConnected()) return;
        Object connection = audioConnection;
        RadioState state = message.transmitState;
        delivery.bind(() -> state != null && state.isCurrent() && audioConnection == connection && host.rig() == rig && !audio.isShutdown());
        try {
            audio.execute(() -> {
                // Uncaught here would take down the app; the incomplete delivery already reports it.
                try { if (delivery.active() && rig.isConnected()) rig.sendWaveData(message, delivery); }
                catch (RuntimeException error) { Log.e(TAG, "Network audio send failed", error); }
            });
        } catch (RejectedExecutionException unavailable) {
            delivery.cancel();
            Log.w(TAG, "Network audio sender busy or closed, skipping waveform");
        }
    }
}
