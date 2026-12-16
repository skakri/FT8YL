package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.ft8transmit.FT8TransmitSignal;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import static org.junit.Assert.*;

public class TransmitRadioBridgeTest {
    private static class Rig extends BaseRig {
        volatile boolean keyed;
        final AtomicInteger releaseFailures = new AtomicInteger();
        volatile long releaseDelayMs;
        final AtomicInteger sends = new AtomicInteger();
        final AtomicInteger sendFailures = new AtomicInteger();
        @Override public void setPTT(boolean on) {
            if (!on && releaseDelayMs > 0) android.os.SystemClock.sleep(releaseDelayMs);
            if (!on && releaseFailures.getAndDecrement() > 0) throw new IllegalStateException("no CAT reply");
            keyed = on;
        }
        @Override public void sendWaveData(Ft8Message message, AudioDelivery delivery) {
            sends.incrementAndGet();
            if (sendFailures.getAndDecrement() > 0) throw new IllegalStateException("socket closed");
            delivery.expect(1);
            delivery.packetSent();
        }
        @Override public boolean isConnected() { return true; }
        @Override public void onReceiveData(byte[] data) {}
        @Override public void readFreqFromRig() {}
        @Override public String getName() { return "test"; }
    }

    private static class Host implements TransmitRadioBridge.Host {
        volatile BaseRig rig;
        volatile boolean mayKey = true;
        volatile long msLeft = 5000;
        final AtomicInteger stopped = new AtomicInteger(), scoOn = new AtomicInteger(), scoOff = new AtomicInteger();
        @Override public BaseRig rig() { return rig; }
        @Override public int controlMode() { return ControlMode.CAT; }
        @Override public boolean mayKey(Ft8Message message) { return mayKey; }
        @Override public long msUntilLatestStart() { return msLeft; }
        @Override public void stopTransmitting() { stopped.incrementAndGet(); }
        @Override public void requireValidated(BaseRig rig) { }
        @Override public void startSco() { scoOn.incrementAndGet(); }
        @Override public void stopSco() { scoOff.incrementAndGet(); }
        @Override public void communicationMode(boolean on) { }
    }

    private int savedMode;
    private Host host;
    private Rig rig;
    private TransmitRadioBridge bridge;
    private final Ft8Message message = new Ft8Message("CQ", "YL3ASK", "KO26");

    @Before public void setUp() {
        message.transmitState = RadioState.current();
        savedMode = preferences().connectMode;
        settings().load("connectMode", String.valueOf(ConnectMode.USB_CABLE));
        GeneralVariables.btListen = false;
        host = new Host();
        rig = new Rig();
        host.rig = rig;
        bridge = new TransmitRadioBridge(host);
    }

    @After public void tearDown() {
        bridge.shutdown();
        settings().load("connectMode", String.valueOf(savedMode));
    }

    @Test public void nativeLinkRequiresSimplexAndHasNoCatBackend() throws Exception {
        settings().load("connectMode", String.valueOf(ConnectMode.NETWORK));
        assertNull(rig.hamlib());
        assertNull(rig.digibrig());
        assertFalse(bridge.validatesTransmitRf());
        assertThrows(java.io.IOException.class, () -> bridge.onPrepareLocalTransmit(7074000, 1500));
        bridge.confirmNetworkSimplex(rig);
        assertNull(bridge.onPrepareLocalTransmit(7074000, 1500));
        host.rig = new Rig();
        assertThrows(java.io.IOException.class, () -> bridge.onPrepareLocalTransmit(7074000, 1500));
        assertThrows(java.io.IOException.class, () -> bridge.onPrepareDigibrigTransmit(7074000, 1500));
    }

    @Test public void keysOnlyWhileTheSlotAllows() {
        host.mayKey = false;
        assertThrows(FT8TransmitSignal.KeySkipped.class, () -> bridge.onBeforeTransmit(message, 1));
        assertFalse(rig.keyed);
        host.mayKey = true;
        bridge.onBeforeTransmit(message, 1);
        assertTrue(rig.keyed);
        assertEquals("SCO did not move out of the way of transmit audio", 2, host.scoOff.get());
    }

    @Test public void cancelledWhileQueuedBehindCat() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        bridge.ptt.execute(() -> { try { busy.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { } });
        Thread swap = new Thread(() -> {
            android.os.SystemClock.sleep(200);
            host.rig = new Rig(); // a reconnect while the key waits
            busy.countDown();
        });
        swap.start();
        assertThrows(FT8TransmitSignal.KeySkipped.class, () -> bridge.onBeforeTransmit(message, 1));
        swap.join();
        assertFalse("the retired rig was keyed", rig.keyed);
        assertEquals(0, host.scoOff.get());
    }

    @Test public void releaseFollowsTheKeyedRigAcrossReplacement() {
        bridge.onBeforeTransmit(message, 1);
        assertTrue(rig.keyed);
        Rig replacement = new Rig();
        replacement.keyed = true;
        host.rig = replacement;
        bridge.onAfterTransmit(message, 1);
        bridge.shutdown();
        bridge.awaitRelease(2000);
        assertFalse("old rig remained keyed", rig.keyed);
        assertTrue("release reached the replacement", replacement.keyed);
    }

    @Test public void queuedReleaseUnkeysOldRigWithoutRoutingReplacementAudio() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        bridge.ptt.execute(() -> {
            try { busy.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        });
        rig.keyed = true;
        bridge.onAfterTransmit(message, 1);
        host.rig = new Rig();
        busy.countDown();
        bridge.ptt.submit(() -> {}).get(5, TimeUnit.SECONDS);
        assertFalse(rig.keyed);
        assertEquals(0, host.scoOn.get());
    }

    @Test public void keyGivesUpAtTheLatestStart() {
        CountDownLatch busy = new CountDownLatch(1);
        bridge.ptt.execute(() -> { try { busy.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { } });
        host.msLeft = 0;
        long start = android.os.SystemClock.elapsedRealtime();
        IllegalStateException late = assertThrows(IllegalStateException.class, () -> bridge.onBeforeTransmit(message, 1));
        assertTrue(late.getMessage().contains("did not key in time"));
        assertTrue(android.os.SystemClock.elapsedRealtime() - start < 1500);
        busy.countDown();
    }

    @Test public void releaseRetriesThenStopsTransmitting() throws Exception {
        rig.keyed = true;
        rig.releaseFailures.set(2);
        bridge.onAfterTransmit(message, 1);
        bridge.ptt.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertFalse("a retried release left the radio keyed", rig.keyed);
        assertEquals(0, host.stopped.get());
        assertEquals(1, host.scoOn.get());

        rig.keyed = true;
        rig.releaseFailures.set(10);
        bridge.onAfterTransmit(message, 1);
        bridge.ptt.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertEquals("a failed release left transmit on", 1, host.stopped.get());
        assertEquals("SCO stayed off after a failed release", 2, host.scoOn.get());
    }

    @Test public void shutdownReleasesEvenWhenPlaybackNeverFinishes() {
        bridge.onBeforeTransmit(message, 1);
        assertTrue(rig.keyed);
        bridge.shutdown();
        bridge.awaitRelease(2000);
        assertFalse(rig.keyed);
    }

    @Test public void slowReleaseFinishesDuringShutdown() {
        rig.keyed = true;
        rig.releaseDelayMs = 500;
        bridge.onAfterTransmit(message, 1);
        bridge.shutdown();
        bridge.awaitRelease(2000);
        assertFalse("shutdown dropped the pending release", rig.keyed);
        assertEquals("shutdown restarted SCO", 0, host.scoOn.get());
        rig.keyed = true;
        rig.releaseDelayMs = 0;
        bridge.onAfterTransmit(message, 1); // after shutdown the release runs here
        assertFalse(rig.keyed);
    }

    @Test public void failedNetworkAudioLeavesDeliveryIncomplete() throws Exception {
        settings().load("connectMode", String.valueOf(ConnectMode.NETWORK));
        rig.sendFailures.set(1);
        AudioDelivery failed = new AudioDelivery();
        bridge.onTransmitByWifi(message, failed);
        AudioDelivery next = new AudioDelivery();
        bridge.onTransmitByWifi(message, next);
        long until = android.os.SystemClock.elapsedRealtime() + 2000;
        while (rig.sends.get() < 2 && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(10);
        Thread.sleep(50);
        assertFalse(failed.complete());
        assertTrue("one failed send broke later audio", next.complete());
    }

    @Test public void slowNetworkSenderIsSerialAndBounded() throws Exception {
        settings().load("connectMode", String.valueOf(ConnectMode.NETWORK));
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch second = new CountDownLatch(1);
        java.util.List<Integer> order = new java.util.concurrent.CopyOnWriteArrayList<>();
        host.rig = new Rig() {
            @Override public void sendWaveData(Ft8Message wave, AudioDelivery delivery) {
                order.add(wave.snr);
                blocked.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException stopped) { return; }
                super.sendWaveData(wave, delivery);
                if (wave.snr == 1) second.countDown();
            }
        };
        AudioDelivery[] deliveries = new AudioDelivery[32];
        try {
            for (int i = 0; i < deliveries.length; i++) {
                Ft8Message wave = new Ft8Message(message);
                wave.transmitState = message.transmitState;
                wave.snr = i;
                bridge.onTransmitByWifi(wave, deliveries[i] = new AudioDelivery());
                if (i == 0) assertTrue(blocked.await(2, TimeUnit.SECONDS));
            }
            assertFalse("concurrent waveform sends " + order, order.size() > 1);
        } finally {
            release.countDown();
        }
        assertTrue(second.await(2, TimeUnit.SECONDS));
        assertEquals(java.util.Arrays.asList(0, 1), order);
        assertTrue(deliveries[0].complete());
        assertTrue(deliveries[1].complete());
        for (int i = 2; i < deliveries.length; i++) assertFalse(deliveries[i].complete());
    }

    @Test public void reconnectAndShutdownRetireActiveAndWaitingAudio() throws Exception {
        settings().load("connectMode", String.valueOf(ConnectMode.NETWORK));
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch replacement = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        Rig old = new Rig() {
            @Override public void sendWaveData(Ft8Message wave, AudioDelivery delivery) {
                blocked.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException stopped) { return; }
                if (delivery.active()) super.sendWaveData(wave, delivery);
            }
        };
        host.rig = old;
        AudioDelivery first = new AudioDelivery(), waiting = new AudioDelivery();
        bridge.onTransmitByWifi(message, first);
        assertTrue(blocked.await(2, TimeUnit.SECONDS));
        bridge.onTransmitByWifi(message, waiting);
        bridge.forgetNetworkSimplex();
        host.rig = new Rig() {
            @Override public void sendWaveData(Ft8Message wave, AudioDelivery delivery) {
                replacement.countDown();
                try { Thread.sleep(5000); }
                catch (InterruptedException stopped) { interrupted.countDown(); }
            }
        };
        AudioDelivery active = new AudioDelivery(), pending = new AudioDelivery();
        bridge.onTransmitByWifi(message, active);
        release.countDown();
        assertTrue(replacement.await(2, TimeUnit.SECONDS));
        assertFalse(first.active());
        assertFalse(waiting.active());
        assertEquals(0, old.sends.get());
        bridge.onTransmitByWifi(message, pending);
        bridge.shutdown();
        assertTrue(interrupted.await(2, TimeUnit.SECONDS));
        assertFalse(active.active());
        assertFalse(pending.active());
    }
}
