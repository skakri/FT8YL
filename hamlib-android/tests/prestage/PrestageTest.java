package radio.yl3ask.ft8yl.digibrig;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class PrestageTest {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    private static void set(Object object, String name, Object value) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }
    private static DigibrigConnector connected(long session, HamlibCatSession cat) throws Exception {
        DigibrigConnector connector = new DigibrigConnector(0, "localhost", new byte[0], "", 19200, 1, 0x70, null, null, null);
        Field active = connector.getClass().getDeclaredField("active");
        active.setAccessible(true);
        ((AtomicBoolean) active.get(connector)).set(true);
        set(connector, "handle", session);
        set(connector, "hamlibCat", cat);
        return connector;
    }
    private static void fails(IORunnable work) throws IOException {
        try { work.run(); throw new AssertionError("operation unexpectedly succeeded"); }
        catch (IOException expected) { }
    }
    private static final HamlibCatSession.LeaseGate READY = action -> action.check();
    private interface IORunnable { void run() throws IOException; }
    public static void main(String[] args) throws Exception {
        long rx = 7074000;
        HamlibCatSession cat = new HamlibCatSession(1, error -> { });
        DigibrigConnector connector = connected(1, cat);
        final long tx = connector.prepareHamlibTransmit(rx, 1000);
        check(tx == 7073500 && cat.radio.writes == 1, "incorrect first preparation");
        check(connector.prepareHamlibTransmit(rx, 1000) == tx && cat.radio.writes == 1,
                "same session and tone performed duplicate CAT setup");
        connector.prestageHamlibTransmit(rx, 1000);
        check(connector.prepareHamlibTransmit(rx, 1000) == tx && cat.radio.writes == 1,
                "repeated prestaging invalidated an identical valid preparation");
        connector.transmitHamlib(new float[1], 1f, 0, rx, tx, READY);
        check(cat.keyed == 1 && cat.released == 1, "successful transmission did not release PTT");
        fails(() -> connector.transmitHamlib(new float[1], 1f, 0, rx, tx, READY));
        check(cat.keyed == 1, "preparation was used twice");

        connector.prepareHamlibTransmit(rx, 1000);
        check(cat.radio.writes == 2, "consumed preparation was reused");
        connector.prepareHamlibTransmit(rx, 2000);
        check(cat.radio.writes == 3, "changed tone did not reprogram TX frequency");
        fails(() -> connector.transmitHamlib(new float[1], 1f, 0, rx, tx, READY));
        check(cat.keyed == 1, "old transmit dial keyed radio");

        final long preparedTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = connector::invalidatePreparedTransmit;
        fails(() -> connector.transmitHamlib(new float[1], 1f, 0, rx, preparedTx, READY));
        HamlibCatSession.beforeKey = null;
        check(cat.keyed == 1, "invalidation immediately before key did not stop PTT");

        final long rejectedTx = connector.prepareHamlibTransmit(rx, 1000);
        fails(() -> connector.transmitHamlib(new float[1], 1f, 0, rx, rejectedTx,
                action -> { throw new IOException("Radio configuration changed"); }));
        check(cat.keyed == 1, "unready radio keyed");

        final long changedBandTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> radio.yl3ask.ft8yl.GeneralVariables.band = 21074000;
        fails(() -> connector.transmitHamlib(new float[1], 1f, 0, rx, changedBandTx, READY));
        HamlibCatSession.beforeKey = null;
        radio.yl3ask.ft8yl.GeneralVariables.band = rx;
        check(cat.keyed == 1, "band change immediately before key did not stop PTT");

        final long movedOffsetTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.audioHz = 1050;
        try {
            connector.transmitHamlib(new float[1], 1f, 0, rx, movedOffsetTx, READY);
            throw new AssertionError("stale audio offset was accepted");
        } catch (DigibrigConnector.OffsetChangedException expected) {
            check(cat.keyed == 1, "stale audio offset keyed the radio");
        }
        HamlibCatSession.beforeKey = null;
        radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.audioHz = 1000;

        final long activatedTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.active = false;
        fails(() -> connector.transmitHamlib(new float[1], 1f, 0, rx, activatedTx, READY));
        HamlibCatSession.beforeKey = null;
        radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.active = true;
        check(cat.keyed == 1, "disabling transmit immediately before key did not stop PTT");

        cat.radio.begin = new CountDownLatch(1);
        cat.radio.resume = new CountDownLatch(1);
        AtomicReference<Throwable> result = new AtomicReference<>();
        Thread preparing = new Thread(() -> {
            try { connector.prepareHamlibTransmit(rx, 2000); result.set(new AssertionError("stale preparation published")); }
            catch (IOException expected) { }
        });
        preparing.start();
        check(cat.radio.begin.await(2, TimeUnit.SECONDS), "preparation did not begin");
        set(connector, "handle", 2L);
        connector.invalidatePreparedTransmit();
        cat.radio.resume.countDown();
        preparing.join(2000);
        check(!preparing.isAlive() && result.get() == null, "reconnect race accepted stale preparation");
        check(cat.keyed == 1, "reconnect race keyed radio");
        connector.disconnect();

        HamlibCatSession disconnectedCat = new HamlibCatSession(3, error -> { });
        DigibrigConnector disconnected = connected(3, disconnectedCat);
        long disconnectedTx = disconnected.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = disconnected::disconnect;
        fails(() -> disconnected.transmitHamlib(new float[1], 1f, 0, rx, disconnectedTx, READY));
        HamlibCatSession.beforeKey = null;
        check(disconnectedCat.keyed == 0, "disconnect immediately before key did not stop PTT");

        HamlibCatSession nextCat = new HamlibCatSession(4, error -> { });
        DigibrigConnector next = connected(4, nextCat);
        radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.audioHz = 1050;
        long nextTx = next.prepareHamlibTransmit(rx, 1050);
        next.transmitHamlib(new float[1], 1f, 0, rx, nextTx, READY);
        check(nextCat.keyed == 1 && nextCat.released == 1, "new offset did not transmit and release");
        radio.yl3ask.ft8yl.GeneralVariables.ft8TransmitSignal.transmitting = false;
        nextCat.radio.begin = new CountDownLatch(1);
        nextCat.radio.resume = new CountDownLatch(0);
        try {
            next.prestageHamlibTransmit(rx, 2000);
            check(nextCat.radio.begin.await(2, TimeUnit.SECONDS), "CAT did not resume after release");
            check(nextCat.radio.lastSplitCheckMillis - nextCat.lastReleaseMillis >= 100,
                    "background CAT restarted before the radio settled");
            check(nextCat.keyed == 1 && nextCat.released == 1, "background CAT changed PTT");
        } finally {
            next.disconnect();
        }
    }
}
