package radio.yl3ask.ft8yl;

import android.app.Instrumentation;
import androidx.lifecycle.Observer;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import radio.yl3ask.ft8yl.connector.ConnectMode;

import static org.junit.Assert.*;

public class ConnectModeTest {
    @Test public void observersReceiveTheNewMode() throws Exception {
        Instrumentation runner = InstrumentationRegistry.getInstrumentation();
        int previous = GeneralVariables.connectMode;
        LinkedBlockingQueue<Integer> seen = new LinkedBlockingQueue<>();
        Observer<Integer> observer = seen::add;
        runner.runOnMainSync(() -> GeneralVariables.mutableconnectMode.observeForever(observer));
        try {
            seen.clear();
            int next = previous == ConnectMode.NETWORK ? ConnectMode.BLUE_TOOTH : ConnectMode.NETWORK;
            GeneralVariables.setConnectMode(next);
            assertEquals(next, GeneralVariables.connectMode);
            assertEquals(Integer.valueOf(next), seen.poll(2, TimeUnit.SECONDS));
        } finally {
            runner.runOnMainSync(() -> GeneralVariables.mutableconnectMode.removeObserver(observer));
            GeneralVariables.setConnectMode(previous);
        }
    }
}
