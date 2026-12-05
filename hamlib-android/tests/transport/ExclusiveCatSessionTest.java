import java.io.Closeable;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;
import radio.yl3ask.ft8yl.hamlib.ExclusiveCatSession;
import radio.yl3ask.ft8yl.rigs.OnConnectReceiveData;

public final class ExclusiveCatSessionTest {
    interface Checked { void run() throws Exception; }
    static void fails(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("expected failure"); }
        catch (IOException expected) { }
    }
    static final class Transport extends BaseRigConnector {
        byte[] sent; boolean fail;
        Transport() { super(0); getOnConnectorStateChanged().onConnected(); }
        @Override public void writeCat(byte[] bytes) throws IOException {
            if (fail) throw new IOException("transport write failed"); sent = bytes;
        }
        @Override public void disconnect() { getOnConnectorStateChanged().onDisconnected(); }
    }
    static final class Rig implements Closeable {
        int closes;
        Runnable onClose;
        @Override public void close() { closes++; if (onClose != null) onClose.run(); }
    }
    static final class Bridge implements ExclusiveCatSession.Bridge {
        final ExclusiveCatSession.Writer writer;
        final ExclusiveCatSession.Failure failure;
        byte[] received; int closes; boolean failDelivery; boolean started; boolean released;
        Bridge(ExclusiveCatSession.Writer writer, ExclusiveCatSession.Failure failure) {
            this.writer=writer; this.failure=failure;
        }
        public String endpoint() { return "fd:42"; }
        public void start() { started=true; }
        public void deliver(byte[] bytes) throws IOException {
            if (failDelivery) throw new IOException("delivery failed"); received=bytes;
        }
        public void releaseRigEnd() { released=true; }
        public void close() { closes++; }
        void send(byte[] data) { try { writer.write(data); } catch (IOException e) { failure.failed(e); } }
    }
    static final class Fixture {
        final Transport transport=new Transport();
        final Rig rig=new Rig();
        final AtomicInteger failures=new AtomicInteger();
        Bridge bridge;
        ExclusiveCatSession<Rig> open() throws IOException {
            return ExclusiveCatSession.open(transport, (writer, failure) -> bridge=new Bridge(writer,failure),
                    endpoint -> { if (!"fd:42".equals(endpoint)) throw new AssertionError(endpoint); return rig; },
                    error -> failures.incrementAndGet());
        }
    }
    public static void main(String[] args) throws Exception {
        Fixture occupied=new Fixture();
        OnConnectReceiveData old=bytes -> {};
        occupied.transport.setOnConnectReceiveData(old);
        fails(occupied::open);
        if(occupied.transport.getOnConnectReceiveData()!=old || occupied.bridge.closes!=1)
            throw new AssertionError("existing receiver was displaced");

        Fixture f=new Fixture(); ExclusiveCatSession<Rig> session=f.open();
        if (!f.bridge.started || !f.bridge.released || session.rig()!=f.rig) throw new AssertionError("open");
        OnConnectReceiveData stale=f.transport.getOnConnectReceiveData();
        byte[] in={1,2}, out={3,4}; stale.onData(in); f.bridge.send(out);
        if (!Arrays.equals(in,f.bridge.received) || !Arrays.equals(out,f.transport.sent)) throw new AssertionError("traffic");
        Transport claimedTransport = f.transport;
        fails(() -> claimedTransport.claimCatReceiver(bytes -> {}, error -> {}));
        try { f.transport.setOnConnectReceiveData(bytes -> {}); throw new AssertionError("replaced owner"); }
        catch (IllegalStateException expected) { }
        Fixture orderly=f;
        f.rig.onClose=() -> orderly.transport.getOnConnectReceiveData().onData(new byte[]{8});
        session.close(); session.close(); stale.onData(new byte[]{9});
        if (f.transport.getOnConnectReceiveData()!=null || f.bridge.closes!=1 || f.rig.closes!=1 || !Arrays.equals(new byte[]{8},f.bridge.received)) throw new AssertionError("close");
        fails(session::rig);

        f=new Fixture(); session=f.open(); f.bridge.failDelivery=true;
        f.transport.getOnConnectReceiveData().onData(in);
        if(f.failures.get()!=1 || f.rig.closes!=1 || f.transport.getOnConnectReceiveData()!=null) throw new AssertionError("delivery failure");
        f.bridge.failure.failed(new IOException("duplicate")); if(f.failures.get()!=1) throw new AssertionError("duplicate failure");

        f=new Fixture(); session=f.open(); f.transport.fail=true; f.bridge.send(out);
        if(f.failures.get()!=1 || f.rig.closes!=1) throw new AssertionError("write failure");

        f=new Fixture(); session=f.open(); f.transport.disconnect();
        if(f.failures.get()!=1 || f.rig.closes!=1 || f.transport.getOnConnectReceiveData()!=null) throw new AssertionError("disconnect");
        f.transport.getOnConnectorStateChanged().onConnected();
        f.transport.claimCatReceiver(bytes -> {}, error -> {});

        Fixture blocked=new Fixture(); CountDownLatch entered=new CountDownLatch(1), resume=new CountDownLatch(1);
        AtomicReference<Throwable> outcome=new AtomicReference<>();
        Thread opening=new Thread(() -> {
            try {
                ExclusiveCatSession.open(blocked.transport, (writer, failure) -> blocked.bridge=new Bridge(writer,failure), endpoint -> {
                    entered.countDown();
                    try { if(!resume.await(3,TimeUnit.SECONDS)) throw new IOException("timeout"); }
                    catch(InterruptedException e) { throw new IOException(e); }
                    return blocked.rig;
                }, error -> blocked.failures.incrementAndGet());
                outcome.set(new AssertionError("open succeeded after disconnect"));
            } catch(IOException expected) { } catch(Throwable error) { outcome.set(error); }
        });
        opening.start(); if(!entered.await(3,TimeUnit.SECONDS)) throw new AssertionError("open timeout");
        blocked.transport.disconnect(); resume.countDown(); opening.join(3000);
        if(opening.isAlive() || outcome.get()!=null || blocked.rig.closes!=1 || blocked.bridge.closes!=1 || blocked.failures.get()!=1 || blocked.transport.getOnConnectReceiveData()!=null)
            throw new AssertionError("disconnect during open", outcome.get());

        Fixture closing=new Fixture(); ExclusiveCatSession<Rig> closingSession=closing.open();
        CountDownLatch closingEntered=new CountDownLatch(1), closingResume=new CountDownLatch(1);
        closing.rig.onClose=() -> {
            closingEntered.countDown();
            try { if(!closingResume.await(3,TimeUnit.SECONDS)) throw new AssertionError("close timeout"); }
            catch(InterruptedException e) { throw new AssertionError(e); }
        };
        Thread closeThread=new Thread(() -> { try { closingSession.close(); } catch(IOException e) { throw new AssertionError(e); } });
        closeThread.start(); if(!closingEntered.await(3,TimeUnit.SECONDS)) throw new AssertionError("close not entered");
        closing.transport.disconnect();
        if(closing.bridge.closes!=1 || closing.failures.get()!=1) throw new AssertionError("disconnect did not abort rig close");
        closingResume.countDown(); closeThread.join(3000);
        if(closeThread.isAlive() || closing.transport.getOnConnectReceiveData()!=null || closing.bridge.closes!=1) throw new AssertionError("close cleanup");
    }
}
