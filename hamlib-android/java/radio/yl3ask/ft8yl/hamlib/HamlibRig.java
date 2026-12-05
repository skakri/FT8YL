package radio.yl3ask.ft8yl.hamlib;

import java.io.Closeable;
import java.io.IOException;

/** Serializes all access to a native rig handle, including shutdown. */
public final class HamlibRig implements Closeable, SplitController.Rig {
    public interface Key { void run() throws IOException; }
    public interface PttLease {
        void armAndKey(byte[] off, Key key) throws IOException;
        void stop() throws IOException;
    }
    private long handle;
    private long splitTxVfo;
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
        return handle;
    }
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
    @Override public synchronized boolean readSplitForPreparation() throws IOException {
        return readSplit(true);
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
    @Override public synchronized boolean isSplit() throws IOException { return getSplit(); }
    @Override public synchronized void enableSplit() throws IOException {
        if (splitTxVfo == 0) throw new IOException("Radio transmit VFO is unknown");
        HamlibNative.enableSplit(checkedHandle(), splitTxVfo);
    }
    @Override public synchronized long readHz() throws IOException { return getFrequency(); }
    @Override public synchronized void setSplitHz(long hz) throws IOException { setSplitFrequency(hz); }
    @Override public synchronized long readSplitHz() throws IOException { return getSplitFrequency(); }
    @Override public synchronized void close() throws IOException {
        if (handle == 0) return;
        try { directPtt.close(); }
        finally { try { HamlibNative.close(handle); } finally { handle = 0; } }
    }
}
