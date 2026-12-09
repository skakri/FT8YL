package radio.yl3ask.ft8yl.hamlib;

import java.io.Closeable;
import java.io.IOException;
import radio.yl3ask.ft8yl.radio.RadioController;

/** Serializes all access to a native rig handle, including shutdown. */
public final class HamlibRig implements Closeable, RadioController.Backend {
    public interface Key { void run() throws IOException; }
    public interface PttLease {
        void armAndKey(byte[] off, Key key) throws IOException;
        void stop() throws IOException;
    }
    private long handle;
    private long splitTxVfo;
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
        HamlibNative.selectVfo(checkedHandle(), vfo);
        long observed = HamlibNative.getVfo(checkedHandle());
        if (observed != 0 && observed != vfo) throw new IOException("Radio selected a different VFO");
    }

    public synchronized void setSplit(boolean on, long txVfo) throws IOException {
        HamlibNative.setSplit(checkedHandle(), on, txVfo);
    }

    public synchronized String[] receiveModes() throws IOException {
        return HamlibNative.receiveModes(checkedHandle());
    }

    public synchronized void setReceiveMode(String mode) throws IOException {
        long rig = checkedHandle();
        if (mode.equals(HamlibNative.getMode(rig, false))) return;
        if (!java.util.Arrays.asList(receiveModes()).contains(mode))
            throw new IOException("Radio does not support " + mode);
        RadioController.State before = read(false);
        if (unknownSplitVfo(before)) {
            HamlibNative.setReceiveMode(rig, mode);
            requireSplitKept();
            return;
        }
        try {
            HamlibNative.setReceiveMode(rig, mode);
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
        HamlibNative.setReceiveLevel(checkedHandle(), gain, value);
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
            if (read != hz) read = getFrequency();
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
        return read(preparing, true);
    }

    /** Read the frequencies and routing needed for a tune, without querying modulation. */
    public synchronized RadioController.State readReceiveTuneRoute() throws IOException {
        return read(false, false);
    }

    private RadioController.State read(boolean preparing, boolean includeModes) throws IOException {
        long rig = checkedHandle();
        long rxVfo = HamlibNative.getVfo(rig);
        long rxHz = getFrequency();
        String rxMode = includeModes ? HamlibNative.getMode(rig, false) : "";
        int capabilities = HamlibNative.splitCapabilities(rig);
        if ((capabilities & 1) == 0) {
            return new RadioController.State(rxVfo, 0, rxHz, 0, capabilities == 0
                    ? RadioController.Split.OFF : RadioController.Split.UNKNOWN, rxMode, "");
        }
        if (!readSplit(preparing))
            return new RadioController.State(rxVfo, rxVfo, rxHz, rxHz, RadioController.Split.OFF, rxMode, "");
        long txVfo = splitTxVfo;
        if (txVfo == 0) return new RadioController.State(rxVfo, 0, rxHz, 0, RadioController.Split.ON);
        long txHz;
        String txMode;
        try {
            txHz = getSplitFrequency();
            // The G90's direct VFO mode query cannot reliably address the other VFO.
            // Mode setup uses the verified single-VFO fallback on that class of rig.
            txMode = !includeModes || rxVfo == 0 ? "" : HamlibNative.getMode(rig, true);
        } catch (IOException error) {
            try { ensureSplit(rxHz, rxVfo, txVfo); }
            catch (IOException restoreError) { error.addSuppressed(restoreError); }
            throw error;
        }
        ensureSplit(rxHz, rxVfo, txVfo);
        return new RadioController.State(rxVfo, txVfo, rxHz, txHz, RadioController.Split.ON, rxMode, txMode);
    }

    @Override public synchronized void writeTx(RadioController.State route, long hz) throws IOException {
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
        if (getFrequency() != rxHz || (rxVfo != 0 && HamlibNative.getVfo(checkedHandle()) != rxVfo))
            throw new IOException("Receive VFO changed during split operation");
        if (!readSplit(false)) HamlibNative.enableSplit(checkedHandle(), txVfo);
        else if (splitTxVfo != txVfo) throw new IOException("Radio transmit VFO changed");
    }
    private final DirectCatPtt directPtt = new DirectCatPtt(on -> HamlibNative.setDirectPtt(checkedHandle(), on));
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
        HamlibNative.setUsbMode(checkedHandle(), digital);
    }
    public synchronized long getFrequency() throws IOException {
        return HamlibNative.getFrequency(checkedHandle());
    }
    public synchronized void setFrequency(long hz) throws IOException {
        if (hz <= 0) throw new IllegalArgumentException("Invalid frequency");
        HamlibNative.setFrequency(checkedHandle(), hz);
    }
    public synchronized boolean getSplit() throws IOException {
        return readSplit(false);
    }
    private boolean readSplit(boolean retryRejected) throws IOException {
        splitTxVfo = 0;
        long info = HamlibNative.getSplitInfo(checkedHandle(), retryRejected);
        splitTxVfo = info >>> 1;
        return (info & 1) != 0;
    }
    public synchronized long getSplitFrequency() throws IOException {
        return HamlibNative.getSplitFrequency(checkedHandle());
    }
    public synchronized void setSplitFrequency(long hz) throws IOException {
        if (hz <= 0) throw new IllegalArgumentException("Invalid frequency");
        HamlibNative.setSplitFrequency(checkedHandle(), hz);
    }
    synchronized byte[] capturePttOff() throws IOException {
        return HamlibNative.capturePttOff(checkedHandle());
    }
    /** Captures Hamlib's release command before asking the router to key. */
    public synchronized void keyWithLease(PttLease lease) throws IOException {
        long rig = checkedHandle();
        byte[] off = capturePttOff();
        try { lease.armAndKey(off, () -> HamlibNative.setDirectPtt(rig, true)); }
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
        HamlibNative.enableSplit(checkedHandle(), splitTxVfo);
    }
    @Override public synchronized void close() throws IOException {
        if (handle == 0) return;
        try { directPtt.close(); }
        finally { try { HamlibNative.close(handle); } finally { handle = 0; } }
    }
}
