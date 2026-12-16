package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;

import org.junit.After;
import org.junit.Test;
import java.util.ArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;
import radio.yl3ask.ft8yl.icom.IComPacketTypes;
import radio.yl3ask.ft8yl.rigs.IcomRig;

import static org.junit.Assert.*;

public class IcomMeterTest {
    // Capture ticks for manual delivery, including callbacks already dequeued at cancellation.
    private final ArrayList<Runnable> ticks = new ArrayList<>();
    private final ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(1) {
        @Override public ScheduledFuture<?> scheduleWithFixedDelay(
                Runnable task, long delay, long period, TimeUnit unit) {
            assertEquals(IComPacketTypes.METER_TIMER_PERIOD_MS, unit.toMillis(period));
            ticks.add(task);
            return super.scheduleWithFixedDelay(task, 1, 1, TimeUnit.DAYS);
        }
    };

    private static class Link extends BaseRigConnector {
        boolean connected = true;
        int requests;
        Link() { super(0); }
        @Override public boolean isConnected() { return connected; }
        @Override public void sendData(byte[] data) { requests++; }
    }

    private final IcomRig rig = new IcomRig(0x94, scheduler);
    private final Link link = new Link();

    @After public void cleanup() { scheduler.shutdownNow(); }

    private int active() {
        scheduler.purge();
        return scheduler.getQueue().size();
    }

    @Test public void replacementAndReconnectRetireOldTicks() {
        assertEquals(0, active());
        rig.setConnector(link);
        rig.setConnector(link);
        assertEquals(1, active());
        ticks.get(1).run();
        assertEquals(0, link.requests);
        rig.setPTT(true);
        link.requests = 0;
        ticks.get(0).run();
        assertEquals(0, link.requests);
        ticks.get(1).run();
        assertEquals(2, link.requests);
        rig.onDisconnecting();
        rig.onDisconnecting();
        assertFalse(rig.isPttOn());
        assertEquals(0, active());

        Link replacement = new Link();
        rig.setConnector(replacement);
        assertEquals(1, active());
        rig.setPTT(true);
        replacement.requests = 0;
        ticks.get(1).run();
        assertEquals(2, link.requests);
        assertEquals(0, replacement.requests);
        ticks.get(2).run();
        assertEquals(2, replacement.requests);
        rig.onDisconnecting();
        assertEquals(0, active());
    }

    @Test public void transportLossDuringFirstRequestStopsThePoll() {
        Link failing = new Link() {
            @Override public void sendData(byte[] data) {
                super.sendData(data);
                if (requests == 2) connected = false;
            }
        };
        rig.setConnector(failing);
        rig.setPTT(true);
        assertEquals(1, failing.requests); // Initial data mode command
        ticks.get(0).run();
        assertEquals(2, failing.requests);
        assertEquals(0, active());
        rig.onDisconnecting();
    }

    @Test public void failedSetupDoesNotPoll() {
        link.connected = false;
        rig.setConnector(link);
        assertTrue(ticks.isEmpty());
        link.connected = true;
        rig.setConnector(link);
        link.connected = false;
        ticks.get(0).run();
        assertEquals(0, active());
        assertEquals(0, link.requests);
    }

    @Test public void pttKeysOverTheNetworkWhateverTheSavedConnection() {
        ArrayList<Object> sent = new ArrayList<>();
        BaseRigConnector lan = new BaseRigConnector(0) {
            @Override public boolean isConnected() { return false; }
            @Override public void sendData(byte[] data) { sent.add(data); }
            @Override public void setPttOn(boolean on) { sent.add(on); }
        };
        int saved = preferences().connectMode;
        try {
            settings().load("connectMode", String.valueOf(radio.yl3ask.ft8yl.connector.ConnectMode.USB_CABLE));
            rig.setConnector(lan);
            rig.setPTT(true);
            assertEquals(2, sent.size());
            assertArrayEquals(radio.yl3ask.ft8yl.rigs.IcomRigConstant.setConnectorDataMode(
                    0xe0, 0x94, (byte) 0x03), (byte[]) sent.get(0));
            assertEquals(Boolean.TRUE, sent.get(1));
            rig.setPTT(false);
            assertEquals(Boolean.FALSE, sent.get(2));
        } finally {
            settings().load("connectMode", String.valueOf(saved));
        }
    }
}
