package radio.yl3ask.ft8yl;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import radio.yl3ask.ft8yl.flex.RadioTcpClient;
import static org.junit.Assert.*;

/** Local TCP endpoints exercise the real reader without a radio or external network. */
public class FlexConnectionTest {
    @Test public void refusalRemoteEofAndIntentionalCloseAreDistinct() throws Exception {
        RadioTcpClient client = new RadioTcpClient();
        LinkedBlockingQueue<String> events = new LinkedBlockingQueue<>();
        client.setOnDataReceiveListener(new RadioTcpClient.OnDataReceiveListener() {
            @Override public void onConnectSuccess() { events.add("connected"); }
            @Override public void onConnectFail() { events.add("failed"); }
            @Override public void onConnectionClosed() { events.add("closed"); }
            @Override public void onDataReceive(byte[] data) { }
        });
        InetAddress local = InetAddress.getByName("127.0.0.1");
        try (Socket refused = new Socket(); ServerSocket server = new ServerSocket(0, 1, local)) {
            refused.bind(new java.net.InetSocketAddress(local, 0));
            server.setSoTimeout(3000);
            client.connect(local.getHostAddress(), refused.getLocalPort());
            assertEquals("failed", events.poll(3, TimeUnit.SECONDS));
            client.connect(local.getHostAddress(), server.getLocalPort());
            try (Socket peer = server.accept()) {
                assertEquals("connected", events.poll(3, TimeUnit.SECONDS));
            }
            assertEquals("closed", events.poll(3, TimeUnit.SECONDS));
            client.connect(local.getHostAddress(), server.getLocalPort());
            try (Socket peer = server.accept()) {
                assertEquals("connected", events.poll(3, TimeUnit.SECONDS));
                client.disconnect();
                peer.setSoTimeout(3000);
                assertEquals(-1, peer.getInputStream().read());
            }
            assertFalse(client.isConnect());
            assertNull(events.poll(200, TimeUnit.MILLISECONDS));
        } finally {
            client.disconnect();
        }
    }
}
