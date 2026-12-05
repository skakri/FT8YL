package radio.yl3ask.ft8yl.hamlib;

import android.os.ParcelFileDescriptor;
import java.io.Closeable;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Private stream socket connecting Hamlib to an existing serial transport. */
public final class PrivateSerialBridge implements Closeable {
    public interface SerialWriter { void write(byte[] bytes) throws IOException; }
    public interface FailureHandler { void onFailure(IOException error); }
    private final ParcelFileDescriptor hamlibEnd;
    private final ParcelFileDescriptor transportEnd;
    private final FileInputStream fromHamlib;
    private final FileOutputStream toHamlib;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final SerialWriter serial;
    private final FailureHandler failure;

    public PrivateSerialBridge(SerialWriter serial, FailureHandler failure) throws IOException {
        ParcelFileDescriptor[] pair = ParcelFileDescriptor.createSocketPair();
        hamlibEnd = pair[0];
        transportEnd = pair[1];
        fromHamlib = new FileInputStream(transportEnd.getFileDescriptor());
        toHamlib = new FileOutputStream(transportEnd.getFileDescriptor());
        this.serial = serial;
        this.failure = failure;
    }
    /** Call while this bridge is alive; Hamlib duplicates the descriptor. */
    public String endpoint() { return "fd:" + hamlibEnd.getFd(); }
    /** Release the original endpoint after Hamlib has duplicated it. */
    public void releaseHamlibEnd() throws IOException { hamlibEnd.close(); }
    public void start() {
        Thread reader = new Thread(() -> {
            try {
                byte[] buffer = new byte[4096];
                int n;
                while (!closed.get() && (n = fromHamlib.read(buffer)) != -1) {
                    if (n != 0) serial.write(Arrays.copyOf(buffer, n));
                }
                if (!closed.get()) throw new IOException("Hamlib serial stream closed");
            } catch (IOException error) {
                if (!closed.get()) failure.onFailure(error);
            }
        }, "hamlib-serial-out");
        reader.start();
    }
    /** Called only by the transport's serial reader. */
    public synchronized void deliver(byte[] bytes) throws IOException {
        if (closed.get()) throw new IOException("Hamlib serial bridge closed");
        toHamlib.write(bytes);
    }
    @Override public void close() throws IOException {
        if (!closed.compareAndSet(false, true)) return;
        IOException error = null;
        try { android.system.Os.shutdown(transportEnd.getFileDescriptor(), android.system.OsConstants.SHUT_RDWR); }
        catch (android.system.ErrnoException ignored) { }
        try { hamlibEnd.close(); } catch (IOException e) { error = e; }
        try { transportEnd.close(); } catch (IOException e) { if (error == null) error = e; }
        if (error != null) throw error;
    }
}
