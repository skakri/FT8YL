package radio.yl3ask.ft8yl;

import org.junit.Test;
import radio.yl3ask.ft8yl.icom.*;
import radio.yl3ask.ft8yl.rigs.IcomCommand;
import static org.junit.Assert.*;

public class RadioRegressionTest {
    @Test public void missingFrequencyPayloadIsIgnored() {
        byte[] empty = {(byte) 0xfe, (byte) 0xfe, (byte) 0xe0, 0x70, 3, (byte) 0xfd};
        assertEquals(-1L, IcomCommand.getCommand(0xe0, 0x70, empty).getFrequency(false));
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
        assertEquals("release udp audio", events.toString());
        assertFalse(rig.opened);
        assertFalse(rig.isPttOn);
    }
}
