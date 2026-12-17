package radio.yl3ask.ft8yl.hamlib;

import java.io.Closeable;
import java.io.IOException;
import radio.yl3ask.ft8yl.radio.RadioController;

/** Serializes all access to a native rig handle, including shutdown. */
public final class HamlibRig implements Closeable, RadioController.Backend {
    /** Opaque identity for UI snapshots. It does not retain the CAT session. */
    public final Object sessionId = new Object();
    public interface Key { void run() throws IOException; }
    public interface PttLease {
        void armAndKey(byte[] off, Key key) throws IOException;
        void stop() throws IOException;
    }
    private long handle;
    private long splitTxVfo;
    // Some A/B rigs acknowledge selection but cannot report the active VFO.
    // Remember only selections made on this handle, never infer them from equal dial values.
    private long selectedRx;
    private boolean singleAddress;
    private volatile boolean cachedPanel;
    public boolean usesCachedTxDial() { return cachedPanel; }

    private long receiveVfo() throws IOException {
        long rig = checkedHandle();
        long observed = remembered("getVfo", () -> HamlibNative.getVfo(rig));
        singleAddress = observed == 0 && listVfos().length == 2;
        cachedPanel = !HamlibNative.directOtherVfo(rig)
                && (observed == 0 || !HamlibNative.directFrequency(rig));
        return singleAddress ? selectedRx : observed;
    }

    private long opposite(long vfo) throws IOException {
        long[] pair = listVfos();
        if (pair.length == 2 && vfo == pair[0]) return pair[1];
        if (pair.length == 2 && vfo == pair[1]) return pair[0];
        throw new IOException("Unknown VFO pair");
    }
    private RadioController.State lastSplitRead;
    private final RadioController controller = new RadioController(this);

    public RadioController controller() { return controller; }

    public synchronized long[] listVfos() throws IOException {
        return HamlibNative.listVfos(checkedHandle());
    }

    public static String vfoName(long vfo) {
        return vfo == 0 ? "" : HamlibNative.vfoName(vfo);
    }

    public synchronized boolean canSetSplit() throws IOException {
        return HamlibNative.splitCapabilities(checkedHandle()) == 3;
    }

    public synchronized void selectVfo(long vfo) throws IOException {
        lastSplitRead = null;
        selectedRx = 0;
        HamlibNative.selectVfo(writing(checkedHandle()), vfo);
        long observed = remembered("getVfo", () -> HamlibNative.getVfo(checkedHandle()));
        if (observed != 0 && observed != vfo) throw new IOException("Radio selected a different VFO");
        selectedRx = vfo;
    }

    private boolean adjusted;

    /** Whether a settings write reached the radio since the last call. */
    public synchronized boolean takeAdjusted() {
        boolean was = adjusted;
        adjusted = false;
        return was;
    }

    /** The G90 cannot report its selected VFO, and its A/B button changes it unseen.
     * Forgetting ours makes {@link #configureRoute} select the RX VFO explicitly. */
    public synchronized void forgetSelectedVfo() {
        if (singleAddress) selectedRx = 0;
        lastSplitRead = null;
    }

    /** In split, the TX VFO's mode follows the RX VFO's. Read like the panel, so a radio that
     * must switch VFOs to see it is checked from our last visit instead of switching again. */
    public synchronized void matchTxMode() throws IOException {
        RadioController.State state = read(false, ReadScope.ACTIVE_PANEL);
        if (state.split != RadioController.Split.ON || state.txVfo == 0 || state.rxMode.isEmpty()
                || state.txMode.isEmpty() || state.txMode.equals(state.rxMode)) return;
        writeTxMode(state, state.rxMode);
        if (!state.rxMode.equals(read(false).txMode))
            throw new IOException("TX VFO mode did not change to " + state.rxMode);
    }

    private void writeTxMode(RadioController.State route, String mode) throws IOException {
        long rig = checkedHandle();
        lastSplitRead = null;
        adjusted = true;
        if (HamlibNative.directOtherVfo(rig)) {
            HamlibNative.setOtherMode(writing(rig), mode);
            return;
        }
        IOException failure = null;
        try {
            if (singleAddress) {
                HamlibNative.selectVfo(writing(rig), route.txVfo);
                HamlibNative.setReceiveMode(writing(rig), mode);
            } else {
                HamlibNative.setSplitMode(writing(rig), mode);
            }
        } catch (IOException error) {
            failure = error;
            throw error;
        } finally {
            try {
                if (singleAddress) HamlibNative.selectVfo(writing(rig), route.rxVfo);
                ensureSplit(route.rxHz, route.rxVfo, route.txVfo);
            } catch (IOException error) {
                if (failure == null) throw error;
                failure.addSuppressed(error);
            }
        }
    }

    public synchronized void setSplit(boolean on, long txVfo) throws IOException {
        lastSplitRead = null;
        adjusted = true;
        long rx = receiveVfo();
        if (on && singleAddress) {
            long wanted = opposite(txVfo);
            if (rx != 0 && rx != wanted) throw new IOException("Select a different TX VFO");
            if (rx == 0) selectVfo(wanted);
        }
        HamlibNative.setSplit(writing(checkedHandle()), on, txVfo);
    }

    /** Establish the saved pair once per handle. A zero TX VFO requests simplex. */
    public synchronized void configureRoute(long rx, long tx) throws IOException {
        RadioController.State current = readActivePanel();
        if (current.split == RadioController.Split.UNKNOWN)
            throw new IOException("Cannot verify split status");
        long[] available = listVfos();
        if ((rx != 0 && java.util.Arrays.stream(available).noneMatch(v -> v == rx))
                || (tx != 0 && (rx == 0 || tx == rx || !canSetSplit()
                || java.util.Arrays.stream(available).noneMatch(v -> v == tx))))
            throw new IOException("Choose a valid VFO pair for this radio");
        // The G90 has no selected-VFO query after opening the connection. Establish
        // RX first, then inspect split again before deciding whether it needs a write.
        if (singleAddress && current.rxVfo == 0 && rx != 0 && tx != 0) {
            selectVfo(rx);
            current = readActivePanel();
        }
        boolean changeRx = rx != 0 && current.rxVfo != rx;
        boolean split = current.split == RadioController.Split.ON;
        if (split && (changeRx || current.txVfo != tx || tx == 0)) {
            if (!canSetSplit()) throw new IOException("Turn split off on the radio");
            setSplit(false, current.rxVfo);
            split = false;
        }
        if (changeRx) {
            adjusted = true;
            selectVfo(rx);
        }
        if (tx != 0 && !split) setSplit(true, tx);
        RadioController.State confirmed = readActivePanel();
        if ((rx != 0 && confirmed.rxVfo != rx)
                || (tx == 0 ? confirmed.split != RadioController.Split.OFF
                : confirmed.split != RadioController.Split.ON || confirmed.txVfo != tx))
            throw new IOException("Radio did not confirm the requested VFO route");
        controller.requireRoute(confirmed);
    }

    public synchronized String[] receiveModes() throws IOException {
        return HamlibNative.receiveModes(checkedHandle());
    }

    public synchronized void setReceiveMode(String mode) throws IOException {
        long rig = checkedHandle();
        if (mode.equals(remembered("getMode,false", () -> HamlibNative.getMode(rig, false)))) return;
        if (!java.util.Arrays.asList(receiveModes()).contains(mode))
            throw new IOException("Radio does not support " + mode);
        adjusted = true;
        RadioController.State before = read(false);
        if (unknownSplitVfo(before)) {
            HamlibNative.setReceiveMode(writing(rig), mode);
            requireSplitKept();
            return;
        }
        try {
            HamlibNative.setReceiveMode(writing(rig), mode);
        } catch (IOException error) {
            if (before.split == RadioController.Split.ON && before.txVfo != 0) {
                try { restoreRoute(before); } catch (IOException restoreError) { error.addSuppressed(restoreError); }
            }
            throw error;
        }
        if (before.split == RadioController.Split.ON && before.txVfo != 0) restoreRoute(before);
    }

    public synchronized String[] agcOptions() throws IOException {
        return HamlibNative.agcOptions(checkedHandle());
    }

    public synchronized double receiveLevel(boolean gain) throws IOException {
        return HamlibNative.receiveLevel(checkedHandle(), gain);
    }

    public synchronized boolean canSetReceiveLevel(boolean gain) throws IOException {
        return HamlibNative.canSetReceiveLevel(checkedHandle(), gain);
    }

    public synchronized void setReceiveLevel(boolean gain, double value) throws IOException {
        HamlibNative.setReceiveLevel(writing(checkedHandle()), gain, value);
    }

    public synchronized void tuneReceive(long hz) throws IOException {
        tuneReceive(read(false), hz);
    }

    public synchronized RadioController.State tuneReceive(RadioController.State before, long hz) throws IOException {
        if (before.rxHz == hz) return before.rxMode.isEmpty() ? read(false) : before;
        if (unknownSplitVfo(before)) {
            setFrequency(hz);
            // A rig may acknowledge the write before its frequency readback updates.
            long read = getFrequency();
            if (read != hz) {
                forget(); // the retry must ask the radio again, not repeat the first answer
                read = getFrequency();
            }
            if (read != hz)
                throw new IOException("Receive dial did not match (requested " + hz + " Hz, read " + read + " Hz)");
            requireSplitKept();
            return read(false);
        }
        try {
            setFrequency(hz);
        } catch (IOException error) {
            if (before.split == RadioController.Split.ON) {
                try { ensureSplit(getFrequency(), before.rxVfo, before.txVfo); }
                catch (IOException restoreError) { error.addSuppressed(restoreError); }
            }
            throw error;
        }
        if (before.split == RadioController.Split.ON) ensureSplit(hz, before.rxVfo, before.txVfo);
        RadioController.State confirmed = read(false);
        // A rig may acknowledge the write before its frequency readback updates.
        if (confirmed.rxHz == before.rxHz && before.sameRoute(confirmed)) confirmed = read(false);
        if (!before.sameRoute(confirmed)
                || (before.split == RadioController.Split.ON && confirmed.txHz != before.txHz))
            throw new IOException("Split route or transmit dial changed while tuning receive");
        if (confirmed.rxHz != hz)
            throw new IOException("Receive dial did not match (requested " + hz + " Hz, read "
                    + confirmed.rxHz + " Hz)");
        return confirmed;
    }

    @Override public synchronized RadioController.State read(boolean preparing) throws IOException {
        return read(preparing, ReadScope.FULL);
    }

    /** Read the route for a tune. Skip modulation queries when direct reads are available. */
    public synchronized RadioController.State readReceiveTuneRoute() throws IOException {
        return read(false, ReadScope.TUNE);
    }

    /** Display only. A single-address radio without direct reads must switch VFOs to read the other dial. */
    public synchronized RadioController.State readActivePanel() throws IOException {
        return read(false, ReadScope.ACTIVE_PANEL);
    }

    private enum ReadScope { FULL, TUNE, ACTIVE_PANEL }

    private RadioController.State read(boolean preparing, ReadScope scope) throws IOException {
        boolean includeModes = scope != ReadScope.TUNE;
        RadioController.State cached = lastSplitRead;
        lastSplitRead = null;
        long rig = checkedHandle();
        long rxVfo = receiveVfo();
        long rxHz = getFrequency();
        String rxMode = includeModes ? remembered("getMode,false", () -> HamlibNative.getMode(rig, false)) : "";
        int capabilities = HamlibNative.splitCapabilities(rig);
        if ((capabilities & 1) == 0) {
            return new RadioController.State(rxVfo, 0, rxHz, 0, capabilities == 0
                    ? RadioController.Split.OFF : RadioController.Split.UNKNOWN, rxMode, "");
        }
        if (!readSplit(preparing))
            return new RadioController.State(rxVfo, rxVfo, rxHz, rxHz, RadioController.Split.OFF, rxMode, "");
        long txVfo = splitTxVfo;
        if (singleAddress && (rxVfo == 0 || txVfo != opposite(rxVfo))) {
            if (preparing) throw new IOException("Select RX and TX VFOs again to establish split");
            return new RadioController.State(rxVfo, 0, rxHz, 0, RadioController.Split.ON, rxMode, "");
        }
        // Without direct reads, preparation reuses the TX dial from our last visit instead of
        // switching VFOs again. begin() still checks the route, RX dial and modes before PTT.
        if (preparing && singleAddress && cachedPanel && cached != null && cached.rxVfo == rxVfo
                && cached.txVfo == txVfo && cached.rxHz == rxHz && cached.rxMode.equals(rxMode)) {
            lastSplitRead = cached;
            return cached;
        }
        if ((scope == ReadScope.ACTIVE_PANEL && cachedPanel) || txVfo == 0) {
            if (txVfo != 0 && cached != null && cached.rxVfo == rxVfo && cached.txVfo == txVfo)
                lastSplitRead = cached;
            return new RadioController.State(rxVfo, txVfo, rxHz,
                    lastSplitRead == null ? 0 : lastSplitRead.txHz, RadioController.Split.ON, rxMode,
                    lastSplitRead == null ? "" : lastSplitRead.txMode);
        }
        if (singleAddress) {
            RadioController.State route = new RadioController.State(rxVfo, txVfo, rxHz, 0,
                    RadioController.Split.ON, rxMode, "");
            return visitOther(route, 0, 0);
        }
        long txHz;
        String txMode;
        try {
            txHz = getSplitFrequency();
            txMode = !includeModes || rxVfo == 0 ? "" : remembered("getMode,true", () -> HamlibNative.getMode(rig, true));
        } catch (IOException error) {
            try { ensureSplit(rxHz, rxVfo, txVfo); }
            catch (IOException restoreError) { error.addSuppressed(restoreError); }
            throw error;
        }
        ensureSplit(rxHz, rxVfo, txVfo);
        lastSplitRead = new RadioController.State(rxVfo, txVfo, rxHz, txHz, RadioController.Split.ON, rxMode, txMode);
        return lastSplitRead;
    }

    /** Without direct reads the TX dial comes from our last visit: re-reading it would switch VFOs at the slot start. */
    @Override public synchronized RadioController.State readBeforeKey() throws IOException {
        RadioController.State state = read(false, ReadScope.ACTIVE_PANEL);
        return state.split != RadioController.Split.ON || state.txHz > 0 ? state : read(false);
    }

    @Override public synchronized void writeSimplex(long hz) throws IOException {
        setFrequency(hz);
    }

    @Override public synchronized boolean changeSplitDial(RadioController.State original,
            long temporary) throws IOException {
        if (!singleAddress) return false;
        RadioController.State active = readActivePanel();
        if (!active.sameRoute(original) || active.rxHz != original.rxHz
                || !active.rxMode.equals(original.rxMode))
            throw new IOException("Receive route changed before transmit");
        visitOther(original, original.txHz, temporary);
        return true;
    }

    /** Read/check/write the other dial: directly where the radio allows it, otherwise while it
     * is explicitly selected. Hamlib's fallback for split writes can reselect RX before sending
     * the frequency on A/B rigs. */
    private RadioController.State visitOther(RadioController.State route, long expected, long target)
            throws IOException {
        long rig = checkedHandle();
        if (!canSetSplit() || route.rxVfo == 0 || route.txVfo != opposite(route.rxVfo))
            throw new IOException("Cannot restore this split route");
        lastSplitRead = null;
        if (HamlibNative.directOtherVfo(rig)) return directOther(rig, route, expected, target);
        long hz;
        String mode;
        IOException failure = null;
        try {
            // Leave split enabled. ensureSplit repairs only radios that drop it on VFO changes.
            HamlibNative.selectVfo(writing(rig), route.txVfo);
            hz = getFrequency();
            mode = remembered("getMode,false", () -> HamlibNative.getMode(rig, false));
            if (target > 0) {
                if (hz != expected || !route.txMode.equals(mode))
                    throw new IOException("Transmit dial or mode changed");
                setFrequency(target);
                hz = getFrequency();
                if (hz != target || !mode.equals(remembered("getMode,false", () -> HamlibNative.getMode(rig, false))))
                    throw new IOException("Transmit dial or mode did not match");
            }
        } catch (IOException error) {
            failure = error;
            throw error;
        } finally {
            try {
                HamlibNative.selectVfo(writing(rig), route.rxVfo);
                ensureSplit(route.rxHz, route.rxVfo, route.txVfo);
            } catch (IOException error) {
                selectedRx = 0;
                if (failure == null) throw error;
                failure.addSuppressed(error);
            }
        }
        if (!route.rxMode.isEmpty() && !route.rxMode.equals(remembered("getMode,false", () -> HamlibNative.getMode(rig, false))))
            throw new IOException("Receive mode changed during split operation");
        lastSplitRead = new RadioController.State(route.rxVfo, route.txVfo, route.rxHz, hz,
                route.split, route.rxMode, mode);
        return lastSplitRead;
    }

    private RadioController.State directOther(long rig, RadioController.State route, long expected, long target)
            throws IOException {
        long hz = remembered("otherFrequency", () -> HamlibNative.otherFrequency(rig));
        String mode = remembered("otherMode", () -> HamlibNative.otherMode(rig));
        if (target > 0) {
            if (hz != expected || !route.txMode.equals(mode)) throw new IOException("Transmit dial or mode changed");
            HamlibNative.setOtherFrequency(writing(rig), target);
            hz = remembered("otherFrequency", () -> HamlibNative.otherFrequency(rig));
            if (hz != target) throw new IOException("Transmit dial did not match");
        }
        lastSplitRead = new RadioController.State(route.rxVfo, route.txVfo, route.rxHz, hz,
                route.split, route.rxMode, mode);
        return lastSplitRead;
    }

    @Override public synchronized void writeTx(RadioController.State route, long hz) throws IOException {
        if (singleAddress) {
            visitOther(route, route.txHz, hz);
            return;
        }
        try {
            setSplitFrequency(hz);
        } catch (IOException error) {
            try { restoreRoute(route); } catch (IOException restoreError) { error.addSuppressed(restoreError); }
            throw error;
        }
        restoreRoute(route);
    }

    private void restoreRoute(RadioController.State route) throws IOException {
        ensureSplit(route.rxHz, route.rxVfo, route.txVfo);
    }

    /** Split is on but the TX VFO cannot be read, so the route cannot be saved and restored. */
    private static boolean unknownSplitVfo(RadioController.State state) {
        return state.split == RadioController.Split.ON && state.txVfo == 0;
    }
    /** Without a known TX VFO split cannot be re-enabled here; tell the user instead. */
    private void requireSplitKept() throws IOException {
        if (!readSplit(false)) throw new IOException("The radio turned split off; turn split back on at the radio");
    }
    private void ensureSplit(long rxHz, long rxVfo, long txVfo) throws IOException {
        if (getFrequency() != rxHz || (rxVfo != 0 && receiveVfo() != rxVfo))
            throw new IOException("Receive VFO changed during split operation");
        if (!readSplit(false)) HamlibNative.enableSplit(writing(checkedHandle()), txVfo);
        else if (splitTxVfo != txVfo) throw new IOException("Radio transmit VFO changed");
    }
    private final DirectCatPtt directPtt = new DirectCatPtt(on -> HamlibNative.setDirectPtt(writing(checkedHandle()), on));
    public static String[] listModels() { return HamlibNative.listModels(); }
    public static int findModel(String maker, String model) throws IOException {
        for (String line : listModels()) {
            String[] parts = line.split("\t", -1);
            if (parts.length == 3 && maker.equalsIgnoreCase(parts[1]) && model.equalsIgnoreCase(parts[2]))
                return Integer.parseInt(parts[0]);
        }
        throw new IOException("Hamlib model not available: " + maker + " " + model);
    }
    public HamlibRig(int model, String endpoint, int civAddress) throws IOException {
        this(model, endpoint, civAddress, null);
    }
    public HamlibRig(int model, String endpoint, int civAddress,
                     PrivateSerialBridge.SerialWriter serialWriter) throws IOException {
        if (endpoint == null || endpoint.isEmpty() || model <= 0 || civAddress < -1 || civAddress > 255)
            throw new IllegalArgumentException("Invalid rig endpoint or CI-V address");
        handle = HamlibNative.openRig(model, endpoint, civAddress, serialWriter);
        if (handle == 0) throw new IOException("Could not open Hamlib rig");
    }
    private long checkedHandle() throws IOException {
        if (handle == 0) throw new IOException("Hamlib rig is closed");
        if (staleInput) {
            staleInput = false;
            HamlibNative.flushInput(handle);
            HamlibNative.pttReleasedExternally(handle);
        }
        return handle;
    }
    private volatile boolean staleInput;
    /**
     * Another writer (the Digibrig router releasing PTT) used the CAT bus. Icom backends do not
     * flush before a transaction, so its echo and ACK would be read as replies to the next
     * command; discard pending input before that command instead. The only such write is the
     * router's PTT release, so Hamlib's cached PTT state is cleared at the same time.
     */
    public void discardInputBeforeNextCommand() { staleInput = true; }
    public synchronized void setUsbMode(boolean digital) throws IOException {
        HamlibNative.setUsbMode(writing(checkedHandle()), digital);
    }
    /** A CAT read; may throw like the native call it wraps. */
    public interface Read<T> { T get() throws IOException; }

    private int coalescing;
    private final java.util.Map<String, Object> remembered = new java.util.HashMap<>();

    /**
     * Run [work] holding this rig, answering a repeated read from the first reply until something
     * is written. A transmit preparation reapplies settings and then plans, each reading the same
     * dials and modes; over a slow CAT link (a G90 at 19200 baud) that was 26 queries for 5 values.
     * Reads outside this scope, such as the check right before keying, always ask the radio.
     */
    public synchronized <T> T coalesceReads(Read<T> work) throws IOException {
        coalescing++;
        try {
            return work.get();
        } finally {
            if (--coalescing == 0) remembered.clear();
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T remembered(String key, Read<T> read) throws IOException {
        if (coalescing == 0) return read.get();
        if (remembered.containsKey(key)) return (T) remembered.get(key);
        T value = read.get();
        remembered.put(key, value);
        return value;
    }

    private void forget() {
        remembered.clear();
    }

    /** Every write passes its handle through here: the radio may now answer differently. */
    private long writing(long handle) {
        remembered.clear();
        return handle;
    }

    public synchronized long getFrequency() throws IOException {
        return remembered("getFrequency", () -> HamlibNative.getFrequency(checkedHandle()));
    }
    public synchronized void setFrequency(long hz) throws IOException {
        if (hz <= 0) throw new IllegalArgumentException("Invalid frequency");
        HamlibNative.setFrequency(writing(checkedHandle()), hz);
    }
    public synchronized boolean getSplit() throws IOException {
        return readSplit(false);
    }
    private boolean readSplit(boolean retryRejected) throws IOException {
        splitTxVfo = 0;
        long info = remembered("getSplitInfo,retryRejected", () -> HamlibNative.getSplitInfo(checkedHandle(), retryRejected));
        splitTxVfo = info >>> 1;
        return (info & 1) != 0;
    }
    public synchronized long getSplitFrequency() throws IOException {
        return remembered("getSplitFrequency", () -> HamlibNative.getSplitFrequency(checkedHandle()));
    }
    public synchronized void setSplitFrequency(long hz) throws IOException {
        if (hz <= 0) throw new IllegalArgumentException("Invalid frequency");
        lastSplitRead = null;
        HamlibNative.setSplitFrequency(writing(checkedHandle()), hz);
    }
    synchronized byte[] capturePttOff() throws IOException {
        return HamlibNative.capturePttOff(checkedHandle());
    }
    /** Captures Hamlib's release command before asking the router to key. */
    public synchronized void keyWithLease(PttLease lease) throws IOException {
        long rig = checkedHandle();
        byte[] off = capturePttOff();
        try { lease.armAndKey(off, () -> HamlibNative.setDirectPtt(writing(rig), true)); }
        catch (IOException | RuntimeException error) {
            try { lease.stop(); } catch (IOException release) { error.addSuppressed(release); }
            throw error;
        }
    }
    /** CAT PTT for a local transport; unlike a router lease, process death cannot guarantee release. */
    public synchronized void setDirectPtt(boolean on) throws IOException {
        directPtt.set(on);
    }
    public synchronized void enableSplit() throws IOException {
        if (splitTxVfo == 0) throw new IOException("Radio transmit VFO is unknown");
        HamlibNative.enableSplit(writing(checkedHandle()), splitTxVfo);
    }
    @Override public synchronized void close() throws IOException {
        if (handle == 0) return;
        try { directPtt.close(); }
        finally { try { HamlibNative.close(handle); } finally { handle = 0; } }
    }
}
