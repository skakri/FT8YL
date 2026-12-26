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
    /** The session's transmitter, which a test can replace. */
    private static final AtomicReference<radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal> TX =
            new AtomicReference<>(new radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal());
    private static DigibrigConnector connected(long session, HamlibCatSession cat) throws Exception {
        DigibrigConnector connector = new DigibrigConnector(0, "localhost", new byte[0], "", 19200, 1, 0x70, null, null, null, TX::get);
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
    private static void testPlayoutClock() {
        DigibrigConnector.PlayoutClock clock = new DigibrigConnector.PlayoutClock();
        check(clock.due(1000), "first frame");
        clock.rendered(1000, 120);
        check(clock.due(1170), "stalled tick");
        clock.rendered(1170, 17 * 120);
        for (int i = 0; i < 16; i++) check(!clock.due(1170), "catch-up charged twice");
        check(clock.due(1180), "next tick");
        clock.rendered(1180, 120);
        clock.rendered(1220, 120);
        check(clock.due(1220), "single frame must leave outstanding ticks");
        clock.rendered(1220, 3 * 120);
        check(!clock.due(1220) && clock.due(1230), "partial catch-up");
    }

    public static void main(String[] args) throws Exception {
        testPlayoutClock();
        long rx = 7074000;
        var writer = radio.yl3ask.ft8yl.RadioState.openSession();
        writer.tune(rx);
        HamlibCatSession cat = new HamlibCatSession(1, error -> { });
        DigibrigConnector connector = connected(1, cat);
        var first = connector.prepareHamlibTransmit(rx, 1000);
        final long tx = first.txDialHz;
        check(tx == 7075000 && cat.radio.writes == 0, "fixed dial was changed");
        check(connector.prepareHamlibTransmit(rx, 1000) == first,
                "same session and tone performed duplicate CAT setup");
        connector.prestageHamlibTransmit(rx, 1000);
        check(connector.prepareHamlibTransmit(rx, 1000) == first,
                "repeated prestaging invalidated an identical valid preparation");
        connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, first, progress -> { }, READY);
        check(cat.keyed == 1 && cat.released == 1, "successful transmission did not release PTT");
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, first, progress -> { }, READY));
        check(cat.keyed == 1, "preparation was used twice");

        check(connector.prepareHamlibTransmit(rx, 1000) != first, "consumed preparation was reused");
        connector.setTxPolicy(radio.yl3ask.ft8yl.radio.RadioController.Policy.CENTER_TONE);
        connector.prepareHamlibTransmit(rx, 2000);
        check(cat.radio.writes == 1 && cat.radio.tx == 7074500, "preparation sets the centered dial while receiving");
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, first, progress -> { }, READY));
        check(cat.keyed == 1, "old transmit dial keyed radio");

        var preparedTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = connector::invalidatePreparedTransmit;
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, preparedTx, progress -> { }, READY));
        HamlibCatSession.beforeKey = null;
        check(cat.keyed == 1, "invalidation immediately before key did not stop PTT");

        var unconfirmed = connector.prepareHamlibTransmit(rx, 1000);
        DigibrigNative.failReceipt = true;
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, unconfirmed, progress -> { }, READY));
        DigibrigNative.failReceipt = false;
        check(!DigibrigNative.pending && cat.keyed == 1, "unconfirmed audio keyed or retained");
        var tooLong = connector.prepareHamlibTransmit(rx, 1000);
        fails(() -> connector.transmitHamlib(new float[1500 * 480], 1f, 0, 0, tooLong, progress -> { }, READY));
        check(!DigibrigNative.pending && cat.keyed == 1, "audio extending beyond the slot keyed PTT");
        var rejectedTx = connector.prepareHamlibTransmit(rx, 1000);
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, rejectedTx, progress -> { },
                action -> { throw new IOException("Radio configuration changed"); }));
        check(cat.keyed == 1, "unready radio keyed");

        var changedBandTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> writer.tune(21074000);
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, changedBandTx, progress -> { }, READY));
        HamlibCatSession.beforeKey = null;
        writer.tune(rx);
        check(cat.keyed == 1, "band change immediately before key did not stop PTT");

        var modeTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> { writer.mode(false, true); writer.mode(false, false); };
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, modeTx, progress -> { }, READY));
        HamlibCatSession.beforeKey = null;
        var oldConnection = connector.prepareHamlibTransmit(rx, 1000);
        writer.disconnect();
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, oldConnection, progress -> { }, READY));
        check(cat.keyed == 1, "obsolete preparation keyed after mode round trip or disconnect");

        var movedOffsetTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> TX.get().audioHz = 1050;
        try {
            connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, movedOffsetTx, progress -> { }, READY);
            throw new AssertionError("stale audio offset was accepted");
        } catch (DigibrigConnector.OffsetChangedException expected) {
            check(cat.keyed == 1, "stale audio offset keyed the radio");
        }
        HamlibCatSession.beforeKey = null;
        TX.get().audioHz = 1000;

        var activatedTx = connector.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = () -> TX.get().active = false;
        fails(() -> connector.transmitHamlib(new float[201 * 480], 1f, 0, 0, activatedTx, progress -> { }, READY));
        HamlibCatSession.beforeKey = null;
        TX.get().active = true;
        check(cat.keyed == 1, "disabling transmit immediately before key did not stop PTT");

        cat.radio.begin = new CountDownLatch(1);
        cat.radio.resume = new CountDownLatch(1);
        AtomicReference<Throwable> result = new AtomicReference<>();
        Thread retuned = new Thread(() -> {
            try { connector.prepareHamlibTransmit(rx, 2000); result.set(new AssertionError("obsolete plan published")); }
            catch (IOException expected) { }
        });
        retuned.start();
        check(cat.radio.begin.await(2, TimeUnit.SECONDS), "preparation did not begin");
        writer.tune(14074000);
        writer.tune(rx);
        cat.radio.resume.countDown();
        retuned.join(2000);
        check(!retuned.isAlive() && result.get() == null, "round trip accepted stale preparation");

        cat.radio.begin = new CountDownLatch(1);
        cat.radio.resume = new CountDownLatch(1);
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

        // A replaced transmitter invalidates a plan prepared for the old one, even with the same
        // session, dial and mode.
        set(connector, "handle", 1L);
        radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal original = TX.get();
        cat.radio.begin = new CountDownLatch(1);
        cat.radio.resume = new CountDownLatch(1);
        result.set(null);
        Thread replaced = new Thread(() -> {
            try { connector.prepareHamlibTransmit(rx, 1000); result.set(new AssertionError("plan published for a replaced transmitter")); }
            catch (IOException expected) { }
        });
        replaced.start();
        check(cat.radio.begin.await(2, TimeUnit.SECONDS), "preparation did not begin");
        TX.set(new radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal());
        cat.radio.resume.countDown();
        replaced.join(2000);
        check(!replaced.isAlive() && result.get() == null, "replaced transmitter accepted stale preparation");
        cat.radio.begin = null;
        var fresh = connector.prepareHamlibTransmit(rx, 1000);
        TX.set(original);
        check(connector.prepareHamlibTransmit(rx, 1000) != fresh, "plan reused for another transmitter");
        check(cat.keyed == 1, "transmitter replacement keyed radio");
        connector.disconnect();

        HamlibCatSession disconnectedCat = new HamlibCatSession(3, error -> { });
        DigibrigConnector disconnected = connected(3, disconnectedCat);
        var disconnectedTx = disconnected.prepareHamlibTransmit(rx, 1000);
        HamlibCatSession.beforeKey = disconnected::disconnect;
        fails(() -> disconnected.transmitHamlib(new float[201 * 480], 1f, 0, 0, disconnectedTx, progress -> { }, READY));
        HamlibCatSession.beforeKey = null;
        check(disconnectedCat.keyed == 0, "disconnect immediately before key did not stop PTT");

        HamlibCatSession nextCat = new HamlibCatSession(4, error -> { });
        DigibrigConnector next = connected(4, nextCat);
        TX.get().audioHz = 1050;
        var nextTx = next.prepareHamlibTransmit(rx, 1050);
        next.transmitHamlib(new float[201 * 480], 1f, 0, 0, nextTx, progress -> { }, READY);
        check(!DigibrigNative.pending && DigibrigNative.activated == 2, "stale prefix activated");
        check(radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal.keyings == cat.keyed + nextCat.keyed,
                "the transmitter was told of a PTT that never happened, or not of one that did");
        check(nextCat.keyed == 1 && nextCat.released == 1, "new offset did not transmit and release");
        TX.get().transmitting = false;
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
