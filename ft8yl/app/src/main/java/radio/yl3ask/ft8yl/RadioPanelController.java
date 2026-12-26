package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.digibrig.HamlibModels;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;
import radio.yl3ask.ft8yl.spectrum.ReceiveSpectrum;

/**
 * One radio session's CAT command queue, radio panel and receive controls, split profile,
 * effective TX policy, receive-mode mapping and reapplication of saved radio settings. It reaches
 * the radio through {@link Link} and Android through {@link Host}.
 */
public final class RadioPanelController {
    /** The connected radio, as the panel needs it. One instance per connection. */
    public interface Link {
        /** The Hamlib rig behind this link, or null for a native network radio. */
        HamlibRig hamlib() throws IOException;
        boolean isConnected();
        /** False while the radio returns to receive after a transmission. */
        default boolean catSettled() { return true; }
        /** A command may have changed the route or dial: drop plans prepared before it. */
        default void invalidatePreparedTransmit() {}
        default RadioController.Policy txPolicy() { return RadioController.Policy.FIXED_DIAL; }
        default void setTxPolicy(RadioController.Policy policy) {
            throw new UnsupportedOperationException("No CAT route");
        }
        default void logCatTrace() {}
        long getFreq();
        void setFreq(long hz);
        boolean tuneNetworkReceive(long hz);
    }

    public interface Host {
        Link link();
        /** Changes when a connection ends, so snapshots of an earlier one are refused. */
        long connection();
        boolean closed();
        boolean transmitting();
        boolean dialBusy();
        void confirmReceive(Link owner, long hz, ReceiveSpectrum spectrum, boolean routeChanged);
        void invalidateDsp();
        void reportError(String message);
        void notice(String message);
        void post(Runnable task);
        void prestage();
        void publish(RadioPanelState panel);
        void publishControls(ReceiveControls controls);
        SharedPreferences preferences(String name);
    }

    public interface RadioCommand {
        void run(HamlibRig rig) throws IOException;
    }

    /** A snapshot of the radio for views: capabilities are captured, the rig objects stay here. */
    public static final class RadioPanelState {
        public final RadioController.State radio;
        public final java.util.List<Long> vfos;
        public final boolean canSetSplit, nativeNetwork;
        public final RadioController.Policy policy;
        /** The connection this snapshot came from; a command for another connection is refused. */
        final long connection;
        /** Whether the radio is reached through Hamlib CAT rather than a native network link. */
        final boolean cat;
        private final Object backendId;
        private final boolean connected, cachedTxDial;

        public boolean automaticDial() {
            return radio != null && ((radio.split == RadioController.Split.ON && policy == RadioController.Policy.CENTER_TONE)
                    || (radio.split == RadioController.Split.OFF && policy == RadioController.Policy.FAKE_IT));
        }

        public boolean usesCachedTxDial() { return cachedTxDial; }

        /** The TX dial minus the RX dial for this tone: 0 in simplex or when the TX dial is unknown. */
        public long txDialOffsetHz(float toneHz) {
            if (radio == null || radio.rxHz <= 0) return 0;
            if (automaticDial()) return RadioController.centeredDial(radio.rxHz, toneHz) - radio.rxHz;
            if (radio.split == RadioController.Split.ON && radio.txHz > 0) return radio.txHz - radio.rxHz;
            return 0;
        }

        public boolean hasRadio() { return connected; }

        public boolean sameSession(RadioPanelState other) {
            return other != null && connection == other.connection && backendId == other.backendId;
        }

        public boolean sameRoute(RadioPanelState other) {
            return sameSession(other) && (radio == null ? other.radio == null
                    : other.radio != null && radio.sameRoute(other.radio));
        }

        RadioPanelState(RadioController.State radio, long[] vfos, boolean canSetSplit,
                        boolean nativeNetwork, RadioController.Policy policy, long connection,
                        boolean connected, HamlibRig backend) {
            this.radio = radio;
            java.util.List<Long> routes = new ArrayList<>(vfos.length);
            for (long vfo : vfos) routes.add(vfo);
            this.vfos = java.util.Collections.unmodifiableList(routes);
            this.canSetSplit = canSetSplit;
            this.nativeNetwork = nativeNetwork;
            this.policy = policy;
            this.connection = connection;
            this.connected = connected;
            this.cat = backend != null;
            this.backendId = cat ? backend.sessionId : null;
            this.cachedTxDial = cat && backend.usesCachedTxDial();
        }
    }

    public static final class ReceiveControls {
        public final java.util.List<String> modes, agc;
        public final double gain, agcValue;
        public final boolean setGain;

        ReceiveControls(String[] modes, String[] agc, double gain, double agcValue, boolean setGain) {
            this.modes = java.util.Collections.unmodifiableList(java.util.Arrays.asList(modes.clone()));
            this.agc = java.util.Collections.unmodifiableList(java.util.Arrays.asList(agc.clone()));
            this.gain = gain;
            this.agcValue = agcValue;
            this.setGain = setGain;
        }
    }

    private final Host host;
    private final java.util.concurrent.ScheduledExecutorService commands =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
    private final java.util.concurrent.atomic.AtomicReference<Object> pendingPanelRead =
            new java.util.concurrent.atomic.AtomicReference<>();
    // Bind compatibility to the connected model, never a pending spinner choice.
    private volatile HamlibModels.Model connectedModel;
    private volatile SplitProfile splitProfile;
    private volatile HamlibRig validatedRadio;
    private volatile String mappedPhoneMode;
    /** The receive controls have not been read since they were last asked for or lost. */
    private volatile boolean controlsDue = true;
    private Object observedBackend;
    private Link observedRadioOwner; // the command thread only
    private RadioController.State observedRadio;

    public RadioPanelController(Host host) { this.host = host; }

    /** The serialized CAT worker; dial writes and meter polls share it. */
    public java.util.concurrent.ScheduledExecutorService commands() { return commands; }

    public void close() { commands.shutdownNow(); }

    /** A new connection to this model, saved under this profile. */
    public void connected(String profile, HamlibModels.Model model) {
        validatedRadio = null;
        splitProfile = new SplitProfile(host.preferences("split_routes"), profile,
                model.id, model.usesCivAddress() ? preferences().civAddress : -1);
        connectedModel = model;
    }

    public void disconnected() {
        validatedRadio = null;
        connectedModel = null;
        mappedPhoneMode = null;
        clearPanel();
    }

    /** The radio lost its connection: transmitting must wait for a confirmed route again. */
    public void connectionLost() {
        validatedRadio = null;
        clearPanel();
    }

    /** The connection came back: transmitting waits until the route is confirmed again. */
    public void unconfirmRoute() { validatedRadio = null; }

    public void requireValidated(Link owner) throws IOException {
        HamlibRig current = owner == null ? null : owner.hamlib();
        if (current == null || owner != host.link() || current != validatedRadio)
            throw new IOException("Confirm radio split settings before transmitting");
    }

    private boolean useG90Compatibility(RadioState state) {
        HamlibModels.Model model = connectedModel;
        return state.phoneMode && model != null && model.isG90()
                && preferences().g90Acc;
    }

    public String hardwareReceiveMode(String requested) {
        return hardwareReceiveMode(requested, RadioState.current());
    }

    private String hardwareReceiveMode(String requested, RadioState state) {
        HamlibModels.Model model = connectedModel;
        return model == null ? requested : model.receiveMode(requested, state.phoneMode,
                useG90Compatibility(state));
    }

    public String selectedReceiveMode(String actual) {
        HamlibModels.Model model = connectedModel;
        return model != null && useG90Compatibility(RadioState.current())
                ? model.originalPhoneMode(actual, mappedPhoneMode) : actual;
    }

    private void applyReceiveMode(HamlibRig rig, String requested) throws IOException {
        RadioState radio = RadioState.current();
        String actual = hardwareReceiveMode(requested, radio);
        rig.setReceiveMode(actual);
        Link owner = host.link();
        if (!radio.isCurrent() || owner == null || rig != owner.hamlib()) return;
        mappedPhoneMode = actual.equals(requested) ? null : requested;
        host.invalidateDsp();
        // Keep the user's choice separate from the mode reported by CAT.
        AppContext.settings().setModulation(radio.phoneMode, requested);
    }

    public void requestReceiveMode(String mode) {
        RadioState radio = RadioState.current();
        queue(rig -> {
            if (radio.isCurrent()) applyReceiveMode(rig, mode);
        }, false);
    }

    public void onG90CompatibilityChanged() {
        HamlibModels.Model model = connectedModel;
        Link link = host.link();
        RadioState state = RadioState.current();
        if (model == null || !model.isG90() || !state.phoneMode || link == null || !link.isConnected()) return;
        queue(rig -> {
            if (!state.isCurrent() || connectedModel != model) return;
            String actual = rig.read(false).rxMode;
            String requested = model.originalPhoneMode(actual, mappedPhoneMode);
            if (state.isCurrent() && !actual.equals(hardwareReceiveMode(requested, state))) applyReceiveMode(rig, requested);
        }, false);
    }

    /** A snapshot of this connection. */
    public RadioPanelState panel(RadioController.State state, long[] vfos, boolean canSetSplit,
                                 boolean nativeNetwork, Link owner, HamlibRig backend) {
        return new RadioPanelState(state, vfos, canSetSplit, nativeNetwork,
                backend == null ? RadioController.Policy.FIXED_DIAL : owner.txPolicy(),
                host.connection(), owner != null && owner.isConnected(), backend);
    }

    private void publish(Link owner, HamlibRig rig) throws IOException {
        if (host.link() != owner) return;
        if (rig == null) {
            host.publish(panel(null, new long[0], false,
                    owner != null && preferences().connectMode == ConnectMode.NETWORK, owner, null));
            return;
        }
        publish(owner, rig, rig.read(false));
    }

    private void publish(Link owner, HamlibRig rig, RadioController.State state) throws IOException {
        if (owner != host.link() || owner.hamlib() != rig) return;
        HamlibModels.Model model = connectedModel;
        String requested = mappedPhoneMode;
        if (requested != null && (model == null || !RadioState.current().phoneMode
                || !requested.equals(model.originalPhoneMode(state.rxMode, requested)))) mappedPhoneMode = null;
        boolean routeChanged = owner != observedRadioOwner || observedBackend != rig.sessionId || observedRadio == null
                || observedRadio.rxVfo != state.rxVfo || !observedRadio.rxMode.equals(state.rxMode);
        host.confirmReceive(owner, state.rxHz, ReceiveSpectrum.fromMode(state.rxMode), routeChanged);
        observedBackend = rig.sessionId;
        observedRadioOwner = owner;
        observedRadio = state;
        long[] vfos = rig.listVfos();
        boolean split = rig.canSetSplit();
        if (owner == host.link() && owner.hamlib() == rig)
            host.publish(panel(state, vfos, split, false, owner, rig));
    }

    public void queue(RadioCommand command, boolean readOnly) {
        queue(command, readOnly, false, null);
    }

    /** Queue a write; {@code finished} runs once it ran, failed or was dropped. */
    public void queue(RadioCommand command, Runnable finished) {
        queue(command, false, false, finished);
    }

    /** A command that confirms the VFO route; transmitting waits for one to succeed. */
    public void queueRoute(RadioCommand command) {
        queue(command, false, true, null);
    }

    private void queue(RadioCommand command, boolean readOnly, boolean validateRoute, Runnable finished) {
        Link owner = host.link();
        if (host.closed()) {
            if (finished != null) finished.run();
            return;
        }
        // Resolve only the session reference here. A queued command must not follow a reconnect.
        final HamlibRig rig;
        try {
            rig = owner == null ? null : owner.hamlib();
        } catch (IOException gone) {
            if (owner == host.link()) clearPanel();
            if (finished != null) finished.run();
            return;
        }
        boolean panelRead = readOnly && command == null && owner != null;
        Object readOwner = rig == null ? owner : rig.sessionId;
        if (panelRead && pendingPanelRead.getAndSet(readOwner) == readOwner) return;
        java.util.concurrent.Executor worker = commands;
        if (finished != null) worker = task -> {
            try { commands.execute(() -> { try { task.run(); } finally { finished.run(); } }); }
            catch (java.util.concurrent.RejectedExecutionException closed) { finished.run(); }
        };
        worker.execute(() -> {
            try {
                if (owner != host.link() || host.transmitting()) return;
                if (readOnly && command == null && host.dialBusy()) return;
                if (!catReady(owner, readOnly)) return;
                if (owner != null && rig != owner.hamlib()) return;
                if (rig == null) {
                    if (readOnly) publish(owner, null);
                    else if (owner != null && owner.isConnected())
                        host.notice("This connection does not expose that radio control");
                    return;
                }
                synchronized (rig) {
                    if (owner != host.link() || owner.hamlib() != rig || host.transmitting()) return;
                    // TX may have completed while this command waited for the rig.
                    if (!catReady(owner, readOnly)) return;
                    if (readOnly && command != null) {
                        command.run(rig);
                        return;
                    }
                    if (!readOnly) {
                        rig.controller().invalidatePlans();
                        owner.invalidatePreparedTransmit();
                        if (command != null) command.run(rig);
                        if (owner != host.link() || owner.hamlib() != rig) return;
                    }
                    if (readOnly)
                        publish(owner, rig, rig.readActivePanel());
                    else
                        publish(owner, rig);
                    if (validateRoute && owner == host.link() && owner.hamlib() == rig) {
                        validatedRadio = rig;
                        host.post(() -> { if (validatedRadio == rig) host.prestage(); });
                    }
                }
            } catch (IOException | RuntimeException error) {
                if (owner == host.link() && !readOnly) {
                    // Debug builds log the CAT bytes behind a rejected command.
                    if (owner != null) owner.logCatTrace();
                    host.reportError(error.getMessage());
                }
                // Only a lost session blanks the panel; one rejected command keeps the last known state.
                if (owner == host.link()) {
                    boolean sessionLost;
                    try { sessionLost = owner == null || !owner.isConnected() || owner.hamlib() == null; }
                    catch (IOException gone) { sessionLost = true; }
                    if (sessionLost) clearPanel();
                    else if (!readOnly) refresh();
                }
            } finally {
                if (panelRead) pendingPanelRead.compareAndSet(readOwner, null);
            }
        });
    }

    /**
     * Read the radio and put back what this connection needs: the saved VFO route, split and TX
     * policy, the receive mode, and in split a TX VFO mode matching the receive mode. Only what
     * differs is written. Runs on connect, from the radio panel, and before each prestaged
     * transmission, so settings changed on the radio itself are restored while TX is enabled.
     */
    private RadioController.Policy reapply(HamlibRig rig, SplitProfile profile) throws IOException {
        rig.takeAdjusted();
        rig.forgetSelectedVfo();
        RadioController.Policy policy = profile.restore(rig);
        RadioState state = RadioState.current();
        if (useG90Compatibility(state)) {
            applyReceiveMode(rig, preferences().phoneModulation);
        } else if (!state.phoneMode) {
            applyMgmMode(rig);
            // The transmit-mode check before keying still rejects a mode FT8 cannot use.
            try { rig.matchTxMode(); }
            catch (IOException error) { host.notice("Could not match the TX VFO mode: " + error.getMessage()); }
        }
        if (rig.takeAdjusted()) {
            // Setting up a new connection is expected; a change made on the radio since is not.
            if (validatedRadio == rig) host.notice("Radio settings restored");
            host.invalidateDsp();
        }
        return policy;
    }

    /** The check a Digibrig connector runs before each prestaged transmission. */
    public RadioController.Settings settingsCheck(BooleanSupplier current) {
        SplitProfile profile = splitProfile;
        return radio -> {
            if (!current.getAsBoolean() || profile != splitProfile) throw new IOException("Radio connection changed");
            Link owner = host.link();
            HamlibRig backend = owner == null ? null : owner.hamlib();
            if (backend == null || backend != radio || backend != validatedRadio)
                throw new IOException("Radio connection changed");
            return reapply(backend, profile);
        };
    }

    /** Reapply saved settings and confirm the route, on connect or on demand. */
    public void reapplySettings(BooleanSupplier current) {
        SplitProfile profile = splitProfile;
        if (profile == null) return;
        queueRoute(rig -> {
            if (!current.getAsBoolean() || profile != splitProfile) throw new IOException("Radio connection changed");
            Link owner = host.link();
            RadioController.Policy policy = reapply(rig, profile);
            if (owner != null && owner == host.link() && owner.hamlib() == rig) owner.setTxPolicy(policy);
        });
    }

    private boolean catReady(Link owner, boolean readOnly) {
        if (owner == null || owner.catSettled()) return true;
        if (!readOnly) host.reportError("Radio is returning to receive");
        return false;
    }

    public void clearPanel() {
        controlsDue = true;
        host.publishControls(null);
        host.publish(null);
    }

    /** Read them again; what is known stays until then, or until the radio is lost. */
    public void refreshReceiveControls() { readReceiveControls(); }

    /** A transmission or a lost connection drops a read: make up for it. */
    public void retryReceiveControls() { if (controlsDue) readReceiveControls(); }

    private void readReceiveControls() {
        controlsDue = false;
        boolean[] read = {false};
        queue(rig -> {
            ReceiveControls controls = new ReceiveControls(rig.receiveModes(), rig.agcOptions(),
                    rig.receiveLevel(true), rig.receiveLevel(false), rig.canSetReceiveLevel(true));
            Link owner = host.link();
            if (owner != null && owner.hamlib() == rig) {
                host.publishControls(controls);
                read[0] = true;
            }
        }, true, false, () -> { if (!read[0]) controlsDue = true; });
    }

    public void requestReceiveLevel(boolean gain, double value) {
        queue(rig -> rig.setReceiveLevel(gain, value), false);
        readReceiveControls();
    }

    public void refresh() { queue(null, true); }

    /**
     * Write a dial from the spectrum to the radio, on the command worker. A snapshot of another
     * connection is refused even at the same frequency. {@code newer} may supply a later target
     * for the same route, so one route check serves several drag positions.
     */
    public void applyDial(RadioPanelState panel, boolean tx, long hz,
                          Function<RadioController.State, Long> newer) throws IOException {
        Link owner = host.link();
        // The same frequency on a new connection is still another radio session.
        if (panel.connection != host.connection()) throw new IOException("Radio session changed");
        if (owner == null || !owner.isConnected() || host.transmitting())
            throw new IOException("Radio tuning is unavailable");
        if (!panel.cat) {
            if (tx || !owner.tuneNetworkReceive(hz))
                throw new IOException("This connection cannot tune the selected VFO");
            return;
        }
        HamlibRig backend = owner.hamlib();
        if (backend == null || panel.backendId != backend.sessionId) throw new IOException("Radio session changed");
        synchronized (backend) {
            if (owner != host.link() || panel.connection != host.connection()
                    || backend != owner.hamlib() || host.transmitting())
                throw new IOException("Radio session changed");
            if (!owner.catSettled()) throw new IOException("Radio is returning to receive");
            RadioController.State current = tx ? backend.read(false) : backend.readReceiveTuneRoute();
            if (!panel.radio.sameRoute(current)) throw new IOException("Radio VFO route changed");
            // A CAT read can outlast several drag positions. Write the latest target on this route.
            Long latest = newer.apply(current);
            long target = latest == null ? hz : latest;
            backend.controller().invalidatePlans();
            owner.invalidatePreparedTransmit();
            RadioController.State confirmed;
            if (tx) {
                if (owner.txPolicy() != RadioController.Policy.FIXED_DIAL || current.split != RadioController.Split.ON || current.txVfo == 0)
                    throw new IOException("TX VFO is unavailable");
                if (target != current.txHz) backend.writeTx(current, target);
                confirmed = target == current.txHz ? current : backend.read(false);
                if (!current.sameRoute(confirmed) || confirmed.txHz != target)
                    throw new IOException("Transmit route or dial did not match");
            } else {
                if (target != current.rxHz) host.invalidateDsp();
                confirmed = backend.tuneReceive(current, target);
            }
            publish(owner, backend, confirmed);
        }
    }

    private void saveRoute(RadioPanelState panel, long rx, long tx, RadioController.Policy policy) {
        SplitProfile profile = splitProfile;
        queueRoute(rig -> {
            if (panel.connection != host.connection() || panel.backendId != rig.sessionId || profile != splitProfile)
                throw new IOException("Radio connection changed");
            RadioController.State current = rig.readActivePanel();
            if (!panel.radio.sameRoute(current)) throw new IOException("Radio VFO route changed");
            validatedRadio = null;
            Link owner = host.link();
            profile.save(rig, rx, tx, policy);
            if (owner == null || owner != host.link() || owner.hamlib() != rig)
                throw new IOException("Radio connection changed");
            owner.setTxPolicy(policy);
            if (rx != current.rxVfo) host.invalidateDsp();
        });
    }

    public void requestVfoRoute(RadioPanelState panel, long rx, long tx) {
        RadioController.Policy policy = panel.policy;
        if (tx != 0 && policy == RadioController.Policy.FAKE_IT) policy = RadioController.Policy.CENTER_TONE;
        if (tx == 0 && policy == RadioController.Policy.CENTER_TONE) policy = RadioController.Policy.FIXED_DIAL;
        saveRoute(panel, rx, tx, policy);
    }

    public void requestSimplex(RadioPanelState panel, boolean fake) {
        saveRoute(panel, panel.radio.rxVfo, 0,
                fake ? RadioController.Policy.FAKE_IT : RadioController.Policy.FIXED_DIAL);
    }

    /** An explicit refresh may switch VFOs, so serialize it like a dial change. */
    public void refreshSplitDial() {
        queue(null, false);
    }

    public void requestTransmitDial(long hz) {
        if (hz <= 0) return;
        queue(rig -> {
            RadioController.State state = rig.read(false);
            Link owner = host.link();
            if (owner == null || owner.hamlib() != rig || owner.txPolicy() != RadioController.Policy.FIXED_DIAL
                    || state.split != RadioController.Split.ON || state.txVfo == 0)
                throw new IOException("No writable fixed split dial");
            rig.writeTx(state, hz);
            if (rig.read(false).txHz != hz) throw new IOException("Transmit dial did not match");
        }, false);
    }

    public void setTxPolicy(RadioPanelState panel, RadioController.Policy value) {
        if (panel.radio.split != RadioController.Split.ON || panel.radio.txVfo == 0) {
            host.notice("Choose the RX / TX pair first");
            return;
        }
        saveRoute(panel, panel.radio.rxVfo, panel.radio.txVfo, value);
    }

    /** MGM keeps the radio on the saved data mode (PKTUSB by default); phone mode leaves the mode alone. */
    public void applyMgmMode(HamlibRig rig) {
        if (RadioState.current().phoneMode) return;
        String mode = preferences().digitalModulation;
        // A mode failure must not undo a band change that already succeeded.
        try { rig.setReceiveMode(mode); }
        catch (IOException error) {
            Link owner = host.link();
            if (owner != null) owner.logCatTrace();
            host.notice("Could not set " + mode + ": " + error.getMessage());
        }
    }
}
