package radio.yl3ask.ft8yl;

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
        boolean connected();
        /** False while the radio returns to receive after a transmission. */
        boolean catSettled();
        /** A command may have changed the route or dial: drop plans prepared before it. */
        void invalidatePreparedTransmit();
        void setTxPolicy(RadioController.Policy policy);
        void logCatTrace();
        long frequency();
        void setFrequency(long hz);
        boolean tuneNetworkReceive(long hz);
    }

    public interface Host {
        Link link();
        /** Changes when a connection ends, so snapshots of an earlier one are refused. */
        long connection();
        boolean closed();
        boolean transmitting();
        boolean dialBusy();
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
            return other != null && connection == other.connection;
        }

        public boolean sameRoute(RadioPanelState other) {
            return sameSession(other) && (radio == null ? other.radio == null
                    : other.radio != null && radio.sameRoute(other.radio));
        }

        RadioPanelState(RadioController.State radio, long[] vfos, boolean canSetSplit,
                        boolean nativeNetwork, RadioController.Policy policy, long connection,
                        boolean connected, boolean cat, boolean cachedTxDial) {
            this.radio = radio;
            java.util.List<Long> routes = new ArrayList<>(vfos.length);
            for (long vfo : vfos) routes.add(vfo);
            this.vfos = java.util.Collections.unmodifiableList(routes);
            this.canSetSplit = canSetSplit;
            this.nativeNetwork = nativeNetwork;
            this.policy = policy;
            this.connection = connection;
            this.connected = connected;
            this.cat = cat;
            this.cachedTxDial = cachedTxDial;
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
    private final java.util.concurrent.atomic.AtomicReference<Link> pendingPanelRead =
            new java.util.concurrent.atomic.AtomicReference<>();
    // Bind compatibility to the connected model, never a pending spinner choice.
    private volatile HamlibModels.Model connectedModel;
    private volatile SplitProfile splitProfile;
    private volatile HamlibRig validatedRadio;
    private volatile String mappedPhoneMode;
    private volatile RadioController.Policy txPolicy = RadioController.Policy.FIXED_DIAL;
    private Link observedRadioOwner; // the command thread only
    private RadioController.State observedRadio;

    public RadioPanelController(Host host) { this.host = host; }

    /** The serialized CAT worker; dial writes and meter polls share it. */
    public java.util.concurrent.ScheduledExecutorService commands() { return commands; }

    public void close() { commands.shutdownNow(); }

    public RadioController.Policy txPolicy() { return txPolicy; }

    /** A new connection to this model, saved under this profile. */
    public void connected(String profile, HamlibModels.Model model) {
        validatedRadio = null;
        txPolicy = RadioController.Policy.FIXED_DIAL;
        splitProfile = new SplitProfile(host.preferences("split_routes"), profile,
                model.id, model.usesCivAddress() ? GeneralVariables.civAddress : -1);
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
        if (current == null || current != validatedRadio)
            throw new IOException("Confirm radio split settings before transmitting");
    }

    private boolean useG90Compatibility() {
        HamlibModels.Model model = connectedModel;
        return GeneralVariables.phoneMode && model != null && model.isG90()
                && host.preferences(HamlibModels.PREFERENCES).getBoolean(HamlibModels.G90_ACC, false);
    }

    public String hardwareReceiveMode(String requested) {
        HamlibModels.Model model = connectedModel;
        return model == null ? requested : model.receiveMode(requested, GeneralVariables.phoneMode,
                useG90Compatibility());
    }

    public String selectedReceiveMode(String actual) {
        HamlibModels.Model model = connectedModel;
        return model != null && useG90Compatibility()
                ? model.originalPhoneMode(actual, mappedPhoneMode) : actual;
    }

    private void applyReceiveMode(HamlibRig rig, String requested) throws IOException {
        boolean phone = GeneralVariables.phoneMode;
        String actual = hardwareReceiveMode(requested);
        rig.setReceiveMode(actual);
        Link owner = host.link();
        if (phone != GeneralVariables.phoneMode || owner == null || rig != owner.hamlib()) return;
        mappedPhoneMode = actual.equals(requested) ? null : requested;
        GeneralVariables.receiveContext.incrementAndGet();
        host.invalidateDsp();
        // Keep the user's choice separate from the mode reported by CAT.
        host.preferences("radio_modes").edit().putString(phone ? "phone" : "mgm", requested).apply();
    }

    public void requestReceiveMode(String mode) {
        boolean phone = GeneralVariables.phoneMode;
        queue(rig -> {
            if (phone == GeneralVariables.phoneMode) applyReceiveMode(rig, mode);
        }, false);
    }

    public void onG90CompatibilityChanged() {
        HamlibModels.Model model = connectedModel;
        Link link = host.link();
        if (model == null || !model.isG90() || !GeneralVariables.phoneMode || link == null || !link.connected()) return;
        queue(rig -> {
            if (!GeneralVariables.phoneMode || connectedModel != model) return;
            String actual = rig.read(false).rxMode;
            String requested = model.originalPhoneMode(actual, mappedPhoneMode);
            if (!actual.equals(hardwareReceiveMode(requested))) applyReceiveMode(rig, requested);
        }, false);
    }

    /** A snapshot of this connection. */
    public RadioPanelState panel(RadioController.State state, long[] vfos, boolean canSetSplit,
                                 boolean nativeNetwork, Link owner, HamlibRig backend) {
        return new RadioPanelState(state, vfos, canSetSplit, nativeNetwork, txPolicy, host.connection(),
                owner != null && owner.connected(), backend != null, backend != null && backend.usesCachedTxDial());
    }

    private void publish(Link owner, HamlibRig rig) throws IOException {
        if (host.link() != owner) return;
        if (rig == null) {
            host.publish(panel(null, new long[0], false,
                    owner != null && GeneralVariables.connectMode == ConnectMode.NETWORK, owner, null));
            return;
        }
        publish(owner, rig, rig.read(false));
    }

    private void publish(Link owner, HamlibRig rig, RadioController.State state) throws IOException {
        if (owner != host.link() || owner.hamlib() != rig) return;
        HamlibModels.Model model = connectedModel;
        String requested = mappedPhoneMode;
        if (requested != null && (model == null || !GeneralVariables.phoneMode
                || !requested.equals(model.originalPhoneMode(state.rxMode, requested)))) mappedPhoneMode = null;
        GeneralVariables.receiveSpectrum = ReceiveSpectrum.fromMode(state.rxMode);
        if (owner != observedRadioOwner || observedRadio == null || observedRadio.rxVfo != state.rxVfo
                || !observedRadio.rxMode.equals(state.rxMode)) {
            GeneralVariables.receiveContext.incrementAndGet();
            host.invalidateDsp();
        }
        observedRadioOwner = owner;
        observedRadio = state;
        if (owner.frequency() != state.rxHz) owner.setFrequency(state.rxHz);
        host.publish(panel(state, rig.listVfos(), rig.canSetSplit(), false, owner, rig));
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
        boolean panelRead = readOnly && command == null && owner != null;
        if (panelRead && pendingPanelRead.getAndSet(owner) == owner) return;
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
                HamlibRig rig = owner == null ? null : owner.hamlib();
                if (rig == null) {
                    if (readOnly) publish(owner, null);
                    else if (owner != null && owner.connected())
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
                        owner.setTxPolicy(txPolicy);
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
                    try { sessionLost = owner == null || !owner.connected() || owner.hamlib() == null; }
                    catch (IOException gone) { sessionLost = true; }
                    if (sessionLost) clearPanel();
                    else if (!readOnly) refresh();
                }
            } finally {
                if (panelRead) pendingPanelRead.compareAndSet(owner, null);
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
        txPolicy = policy;
        if (useG90Compatibility()) {
            applyReceiveMode(rig, host.preferences("radio_modes").getString("phone", "USB"));
        } else if (!GeneralVariables.phoneMode) {
            applyMgmMode(rig);
            // The transmit-mode check before keying still rejects a mode FT8 cannot use.
            try { rig.matchTxMode(); }
            catch (IOException error) { host.notice("Could not match the TX VFO mode: " + error.getMessage()); }
        }
        if (rig.takeAdjusted()) {
            host.notice("Radio settings restored");
            GeneralVariables.receiveContext.incrementAndGet();
            host.invalidateDsp();
        }
        return policy;
    }

    /** The check a Digibrig connector runs before each prestaged transmission. */
    public RadioController.Settings settingsCheck(BooleanSupplier current) {
        SplitProfile profile = splitProfile;
        return radio -> {
            if (!current.getAsBoolean() || profile != splitProfile) throw new IOException("Radio connection changed");
            return reapply((HamlibRig) radio, profile);
        };
    }

    /** Reapply saved settings and confirm the route, on connect or on demand. */
    public void reapplySettings(BooleanSupplier current) {
        SplitProfile profile = splitProfile;
        if (profile == null) return;
        queueRoute(rig -> {
            if (!current.getAsBoolean() || profile != splitProfile) throw new IOException("Radio connection changed");
            reapply(rig, profile);
        });
    }

    private boolean catReady(Link owner, boolean readOnly) {
        if (owner == null || owner.catSettled()) return true;
        if (!readOnly) host.reportError("Radio is returning to receive");
        return false;
    }

    public void clearPanel() {
        host.publishControls(null);
        host.publish(null);
    }

    public void refreshReceiveControls() {
        host.publishControls(null);
        readReceiveControls();
    }

    private void readReceiveControls() {
        queue(rig -> host.publishControls(new ReceiveControls(
                rig.receiveModes(), rig.agcOptions(), rig.receiveLevel(true),
                rig.receiveLevel(false), rig.canSetReceiveLevel(true))), true);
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
        if (owner == null || !owner.connected() || host.transmitting())
            throw new IOException("Radio tuning is unavailable");
        if (!panel.cat) {
            if (tx || !owner.tuneNetworkReceive(hz))
                throw new IOException("This connection cannot tune the selected VFO");
            return;
        }
        HamlibRig backend = owner.hamlib();
        if (backend == null) throw new IOException("Radio session changed");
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
                if (txPolicy != RadioController.Policy.FIXED_DIAL || current.split != RadioController.Split.ON || current.txVfo == 0)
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
            if (panel.connection != host.connection() || profile != splitProfile)
                throw new IOException("Radio connection changed");
            RadioController.State current = rig.readActivePanel();
            if (!panel.radio.sameRoute(current)) throw new IOException("Radio VFO route changed");
            validatedRadio = null;
            profile.save(rig, rx, tx, policy);
            txPolicy = policy;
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
            if (txPolicy != RadioController.Policy.FIXED_DIAL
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
        if (GeneralVariables.phoneMode) return;
        String mode = host.preferences("radio_modes").getString("mgm", "PKTUSB");
        // A mode failure must not undo a band change that already succeeded.
        try { rig.setReceiveMode(mode); }
        catch (IOException error) {
            Link owner = host.link();
            if (owner != null) owner.logCatTrace();
            host.notice("Could not set " + mode + ": " + error.getMessage());
        }
    }
}
