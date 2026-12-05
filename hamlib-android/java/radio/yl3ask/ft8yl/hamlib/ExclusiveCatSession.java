package radio.yl3ask.ft8yl.hamlib;

import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;
import radio.yl3ask.ft8yl.rigs.OnConnectReceiveData;

/** Owns one connector's CAT stream and a single serialized rig handle. */
public final class ExclusiveCatSession<R extends Closeable> implements Closeable {
    public interface Bridge extends Closeable {
        String endpoint();
        void start();
        void deliver(byte[] bytes) throws IOException;
        void releaseRigEnd() throws IOException;
    }
    public interface BridgeFactory { Bridge create(Writer writer, Failure failure) throws IOException; }
    public interface Writer { void write(byte[] bytes) throws IOException; }
    public interface Failure { void failed(IOException error); }
    public interface RigFactory<R> { R open(String endpoint) throws IOException; }

    private final BaseRigConnector transport;
    private final Failure failure;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean failureReported = new AtomicBoolean();
    private final AtomicBoolean bridgeClosed = new AtomicBoolean();
    private final Object stateLock = new Object();
    private final OnConnectReceiveData receiver = this::receive;
    private volatile Bridge bridge;
    private volatile boolean gracefulClosing;
    private R rig;

    private ExclusiveCatSession(BaseRigConnector transport, Failure failure) {
        this.transport = transport;
        this.failure = failure;
    }

    /** The caller must run this method off the UI thread after transport connection. */
    public static <R extends Closeable> ExclusiveCatSession<R> open(
            BaseRigConnector transport, BridgeFactory bridges, RigFactory<R> rigs,
            Failure failure) throws IOException {
        if (transport == null || bridges == null || rigs == null || failure == null)
            throw new IllegalArgumentException("session dependencies");
        ExclusiveCatSession<R> session = new ExclusiveCatSession<>(transport, failure);
        try {
            Bridge created = bridges.create(transport::writeCat, session::failed);
            synchronized (session.stateLock) {
                if (session.closed.get()) {
                    created.close();
                    throw new IOException("CAT session closed while opening");
                }
                session.bridge = created;
                transport.claimCatReceiver(session.receiver, session::failed);
            }
            created.start();
            R opened = rigs.open(created.endpoint());
            if (opened == null) throw new IOException("CAT rig factory returned no rig");
            synchronized (session.stateLock) {
                if (session.closed.get()) {
                    opened.close();
                    throw new IOException("CAT session closed while opening");
                }
                session.rig = opened;
            }
            created.releaseRigEnd();
            if (session.closed.get()) throw new IOException("CAT session closed while opening");
            return session;
        } catch (IOException | RuntimeException error) {
            try { session.close(); } catch (IOException closeError) { error.addSuppressed(closeError); }
            throw error;
        }
    }
    public R rig() throws IOException {
        synchronized (stateLock) {
            if (closed.get() || rig == null) throw new IOException("CAT session is closed");
            return rig;
        }
    }
    private void receive(byte[] bytes) {
        Bridge current = bridge;
        if ((closed.get() && !gracefulClosing) || current == null) return;
        try { current.deliver(bytes); }
        catch (IOException error) { if (!closed.get() || gracefulClosing) failed(error); }
    }
    private void failed(IOException error) {
        boolean interruptClose;
        synchronized (stateLock) {
            if (closed.get() && !gracefulClosing) return;
            if (!failureReported.compareAndSet(false, true)) return;
            interruptClose = closed.get();
        }
        try {
            if (interruptClose) closeBridge(bridge);
            else {
                closeInternal(false);
                if (gracefulClosing) closeBridge(bridge);
            }
        } catch (IOException closeError) { error.addSuppressed(closeError); }
        failure.failed(error);
    }
    @Override public void close() throws IOException {
        closeInternal(true);
    }
    private void closeBridge(Bridge currentBridge) throws IOException {
        if (currentBridge != null && bridgeClosed.compareAndSet(false, true)) currentBridge.close();
    }
    private void closeInternal(boolean graceful) throws IOException {
        Bridge currentBridge;
        R currentRig;
        synchronized (stateLock) {
            if (!closed.compareAndSet(false, true)) return;
            currentBridge = bridge;
            currentRig = rig;
            rig = null;
            gracefulClosing = graceful && currentRig != null;
            if (!gracefulClosing) {
                transport.releaseCatReceiver(receiver);
                bridge = null;
            }
        }
        IOException error = null;
        // On orderly close the rig may need to send and receive PTT-OFF first.
        // On failure shut down the stream first to unblock pending Hamlib I/O.
        if (!gracefulClosing) {
            try { closeBridge(currentBridge); } catch (IOException e) { error = e; }
        }
        if (currentRig != null) {
            try { currentRig.close(); }
            catch (IOException e) { if (error == null) error = e; else error.addSuppressed(e); }
        }
        if (gracefulClosing) {
            synchronized (stateLock) {
                gracefulClosing = false;
                transport.releaseCatReceiver(receiver);
                bridge = null;
            }
            try { closeBridge(currentBridge); }
            catch (IOException e) { if (error == null) error = e; else error.addSuppressed(e); }
        }
        if (error != null) throw error;
    }
}
