package radio.yl3ask.ft8yl.bluetooth;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.*;

public class BluetoothSerialServiceTest {
    private static class Socket extends BluetoothSerialSocket {
        BluetoothSerialListener events;
        boolean closed;
        Socket(Context context) { super(context, null); }
        @Override void connect(BluetoothSerialListener listener) { events = listener; }
        @Override void disconnect() { closed = true; }
    }

    private static BluetoothSerialListener listener(List<String> log, String name) {
        return new BluetoothSerialListener() {
            @Override public void onSerialConnect() { log.add(android.os.Looper.myLooper() == android.os.Looper.getMainLooper() ? name : "wrong thread"); }
            @Override public void onSerialConnectError(Exception e) { log.add(name + " failed"); }
            @Override public void onSerialRead(byte[] data) { log.add(name + " data"); }
            @Override public void onSerialIoError(Exception e) { log.add(name + " lost"); }
        };
    }

    @Test public void queuedAndLateSocketEventsCannotReachNewBinding() {
        var runner = InstrumentationRegistry.getInstrumentation();
        var service = new BluetoothSerialService();
        var first = new Socket(runner.getTargetContext());
        var next = new Socket(runner.getTargetContext());
        List<String> log = new ArrayList<>();
        runner.runOnMainSync(() -> {
            try {
                service.connect(first, listener(log, "old"));
                first.events.onSerialConnect();
                first.events.onSerialRead(new byte[]{1});
                service.disconnect();
                service.connect(next, listener(log, "new"));
                first.events.onSerialIoError(new java.io.IOException());
                next.events.onSerialConnect();
            } catch (java.io.IOException error) {
                throw new AssertionError(error);
            }
        });
        runner.runOnMainSync(() -> {
            assertTrue(first.closed);
            assertFalse(next.closed);
            assertEquals(Collections.singletonList("new"), log);
            service.disconnect();
        });
        assertTrue(next.closed);
    }
}
