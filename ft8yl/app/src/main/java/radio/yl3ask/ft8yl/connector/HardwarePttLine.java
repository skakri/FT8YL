package radio.yl3ask.ft8yl.connector;

import java.io.Closeable;
import java.io.IOException;

/** Serializes one locally controlled PTT line and releases it on orderly close.
 * A disconnected device or process death can prevent deassertion; a remote
 * watchdog is required when release must be guaranteed in those cases. */
public final class HardwarePttLine implements Closeable {
    public interface Port { void setAsserted(boolean asserted) throws IOException; }
    private final Port port;
    private boolean possiblyKeyed;
    private boolean closed;

    /** Start from a known released state before the line can be keyed. */
    public HardwarePttLine(Port port) throws IOException {
        if (port == null) throw new IllegalArgumentException("port");
        this.port = port;
        port.setAsserted(false);
    }
    public synchronized void setKeyed(boolean keyed) throws IOException {
        if (closed) throw new IOException("PTT line is closed");
        if (!keyed) {
            if (possiblyKeyed) {
                port.setAsserted(false);
                possiblyKeyed = false;
            }
            return;
        }
        if (possiblyKeyed) return;
        // A failed write can still have reached the device; attempt release.
        possiblyKeyed = true;
        try { port.setAsserted(true); }
        catch (IOException keyError) {
            try { port.setAsserted(false); possiblyKeyed = false; }
            catch (IOException releaseError) { keyError.addSuppressed(releaseError); }
            throw keyError;
        }
    }
    public synchronized boolean isClosed() { return closed; }
    @Override public synchronized void close() throws IOException {
        if (closed) return;
        try {
            if (possiblyKeyed) {
                port.setAsserted(false);
                possiblyKeyed = false;
            }
        } finally { closed = true; }
    }
}
