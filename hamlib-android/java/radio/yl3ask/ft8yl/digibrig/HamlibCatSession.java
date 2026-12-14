package radio.yl3ask.ft8yl.digibrig;

import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.hamlib.PrivateSerialBridge;
import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Exclusive CAT-stream owner for one authenticated Digibrig session. */
public final class HamlibCatSession implements Closeable {
    public interface FailureHandler { void failed(IOException error); }
    private final long connection;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final PrivateSerialBridge bridge;
    private final PrivateSerialBridge.SerialWriter serial;
    private final ThreadLocal<Long> keyLease = new ThreadLocal<>();
    private final FailureHandler failure;
    // Release builds do not retain CAT bytes.
    private final CatTrace trace = radio.yl3ask.ft8yl.BuildConfig.DEBUG ? new CatTrace() : null;
    private volatile HamlibRig rig;

    public HamlibCatSession(long connection, FailureHandler failure) throws IOException {
        if (connection == 0 || failure == null) throw new IllegalArgumentException();
        this.connection = connection;
        this.failure = failure;
        this.serial = bytes -> {
            if (closed.get()) throw new IOException("CAT session closed");
            if (trace != null) trace.record(true, bytes);
            Long generation = keyLease.get();
            if (generation == null) DigibrigNative.sendSerial(connection, bytes);
            else DigibrigNative.sendCatPtt(connection, generation, bytes);
        };
        this.bridge = new PrivateSerialBridge(serial, this::reportFailure);
    }
    /** Call off the UI thread after the QUIC session has been configured. */
    public void open(int model, int civAddress) throws IOException {
        Thread input = new Thread(() -> {
            try {
                while (!closed.get()) {
                    byte[] data = DigibrigNative.readSerial(connection);
                    if (data == null) throw new IOException("CAT stream closed");
                    if (data.length != 0) {
                        if (trace != null) trace.record(false, data);
                        bridge.deliver(data);
                    }
                }
            } catch (IOException error) {
                if (!closed.get()) reportFailure(error);
            }
        }, "hamlib-serial-in");
        input.start();
        try {
            HamlibRig opened = new HamlibRig(model, bridge.endpoint(), civAddress, serial);
            synchronized (this) {
                if (closed.get()) { opened.close(); throw new IOException("CAT session closed"); }
                rig = opened;
            }
            bridge.releaseHamlibEnd();
        } catch (IOException | RuntimeException error) {
            try { close(); } catch (IOException closeError) { error.addSuppressed(closeError); }
            throw error;
        }
    }
    private void reportFailure(IOException error) {
        if (closed.compareAndSet(false, true)) {
            try { bridge.close(); } catch (IOException closeError) { error.addSuppressed(closeError); }
            failure.failed(error);
        }
    }
    public HamlibRig rig() throws IOException {
        HamlibRig current = rig;
        if (closed.get() || current == null) throw new IOException("CAT session is not ready");
        return current;
    }
    /** Debug-only raw serial snapshot; chunks may be partial CAT frames. */
    public java.util.function.Supplier<String> captureTrace(long since) {
        return trace == null ? null : trace.capture(since);
    }
    /** Uses Hamlib-generated CAT PTT commands with the router's release lease. */
    public interface BeforeKey { void check() throws IOException; }
    public interface LeaseGate { void run(BeforeKey action) throws IOException; }
    public void keyWithLease(BeforeKey beforeKey, LeaseGate gate) throws IOException {
        if (!DigibrigNative.supportsCatPtt(connection))
            throw new IOException("Router does not support the CAT PTT watchdog");
        rig().keyWithLease(new HamlibRig.PttLease() {
            @Override public void armAndKey(byte[] off, HamlibRig.Key key) throws IOException {
                if (closed.get()) throw new IOException("CAT session closed");
                gate.run(() -> {
                    beforeKey.check();
                    if (closed.get()) throw new IOException("CAT session closed");
                    long generation = DigibrigNative.armCatPtt(connection, off);
                    beforeKey.check();
                    if (closed.get()) throw new IOException("CAT session closed");
                    keyLease.set(generation);
                    try { key.run(); }
                    finally { keyLease.remove(); }
                });
                // A concurrent close may have started while the lease was armed.
                if (closed.get()) {
                    DigibrigNative.stopCatPtt(connection);
                    throw new IOException("CAT session closed while keying");
                }
            }
            @Override public void stop() throws IOException {
                DigibrigNative.stopCatPtt(connection);
                markRouterWrite();
            }
        });
    }
    public void releasePtt() throws IOException {
        DigibrigNative.stopCatPtt(connection);
        markRouterWrite();
    }
    /** The router wrote the PTT release itself; Hamlib must not read its echo as a reply. */
    private void markRouterWrite() {
        HamlibRig current = rig;
        if (current != null) current.discardInputBeforeNextCommand();
    }

    /** The transport owner must close the QUIC connection to unblock readSerial. */
    @Override public void close() throws IOException {
        if (!disposed.compareAndSet(false, true)) return;
        closed.set(true);
        IOException error = null;
        // Stop the router's lease even if the QUIC transport remains connected.
        try { DigibrigNative.stopCatPtt(connection); } catch (IOException e) { error = e; }
        try { bridge.close(); } catch (IOException e) { if (error == null) error = e; else error.addSuppressed(e); }
        HamlibRig current;
        synchronized (this) { current = rig; rig = null; }
        if (current != null) {
            try { current.close(); }
            catch (IOException e) { if (error == null) error = e; else error.addSuppressed(e); }
        }
        if (error != null) throw error;
    }
}
