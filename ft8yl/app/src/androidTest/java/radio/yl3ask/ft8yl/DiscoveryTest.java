package radio.yl3ask.ft8yl;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiscoveryTest {
    @Test public void stableSnapshotsWhileRadiosAppearAndExpire() {
        RadioDiscovery<String> devices = new RadioDiscovery<String>() {};
        devices.discover("A"::equals, () -> "A", ignored -> fail());
        List<String> first = devices.radios.getValue();
        devices.discover("A"::equals, () -> { throw new AssertionError(); }, ignored -> {});
        devices.discover("B"::equals, () -> "B", ignored -> fail());
        assertEquals(2, devices.radios.getValue().size());
        devices.expire("A"::equals);
        assertEquals("B", devices.radios.getValue().get(0));
        assertEquals(1, first.size());
        assertEquals("A", first.get(0));
    }
}
