package radio.yl3ask.ft8yl;

import org.junit.Test;
import radio.yl3ask.ft8yl.icom.*;
import radio.yl3ask.ft8yl.rigs.CivRig;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public class RadioRegressionTest {
    private static class Receiver extends CivRig {
        final ArrayList<Long> frequencies = new ArrayList<>();
        Receiver() { setCivAddress(0x70); }
        @Override public void setFreq(long hz) { frequencies.add(hz); }
        @Override protected void meter(int type, byte[] payload) { fail("unexpected meter"); }
        @Override public void readFreqFromRig() {}
        @Override public boolean isConnected() { return false; }
        @Override public void setUsbModeToRig() {}
        @Override public void setFreqToRig() {}
        @Override public String getName() { return "test"; }
    }

    @Test public void fragmentedAndCoalescedReplies() {
        Receiver rig = new Receiver();
        byte[] frame = {(byte) 0xfe, (byte) 0xfe, 0, 0x70, 3, 0, 0x40, 0x07, 0x14, 0, (byte) 0xfd};
        for (byte b : frame) rig.onReceiveData(new byte[]{b});
        byte[] pair = Arrays.copyOf(frame, frame.length * 2);
        System.arraycopy(frame, 0, pair, frame.length, frame.length);
        rig.onReceiveData(pair);
        frame[3] = 0x71;
        rig.onReceiveData(frame);
        assertEquals(Arrays.asList(14074000L, 14074000L, 14074000L), rig.frequencies);
    }

    @Test public void missingFrequencyPayloadIsIgnored() {
        byte[] empty = {(byte) 0xfe, (byte) 0xfe, (byte) 0xe0, 0x70, 3, (byte) 0xfd};
        Receiver rig = new Receiver();
        rig.onReceiveData(empty);
        assertTrue(rig.frequencies.isEmpty());
    }

    @Test public void wifiUnkeysBeforeClosingEvenOnSendFailure() {
        StringBuilder events = new StringBuilder();
        WifiRig rig = new XieGuWifiRig("localhost", 0, "", "") {
            @Override public void setPttOn(boolean on) {
                assertFalse(on);
                events.append("release ");
                throw new IllegalStateException("simulated send failure");
            }
            @Override public void closeAudio() { events.append("audio"); }
        };
        rig.controlUdp = new ControlUdp("", "", "localhost", 0) {
            @Override public void closeAll() { events.append("udp "); }
        };
        rig.opened = rig.isPttOn = true;
        rig.close();
        rig.close();
        assertEquals("release udp audio", events.toString());
        assertFalse(rig.opened);
        assertFalse(rig.isPttOn);
    }
}
