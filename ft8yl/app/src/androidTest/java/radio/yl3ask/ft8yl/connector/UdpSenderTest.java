package radio.yl3ask.ft8yl.connector;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import radio.yl3ask.ft8yl.flex.RadioUdpClient;
import radio.yl3ask.ft8yl.icom.IcomUdpClient;
import static org.junit.Assert.*;

public class UdpSenderTest {
    private static final class SlowSocket extends DatagramSocket {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final List<Integer> writes = new java.util.concurrent.CopyOnWriteArrayList<>();

        SlowSocket() throws SocketException { super(); }

        @Override public void send(DatagramPacket packet) throws IOException {
            started.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("timed out");
            } catch (InterruptedException stopped) {
                throw new IOException(stopped);
            }
            writes.add(packet.getData()[0] & 255);
        }
    }

    private static AudioDelivery submit(UdpSender sender, int index, boolean audio) {
        AudioDelivery delivery = new AudioDelivery();
        delivery.expect(1);
        sender.send(new DatagramPacket(new byte[]{(byte) index}, 1), audio, audio ? delivery : null,
                error -> { throw new AssertionError(error); });
        return delivery;
    }

    @Test public void slowSocketBoundsAudioAndPreservesOrderIncludingControl() throws Exception {
        UdpSender sender = new UdpSender();
        try (SlowSocket socket = new SlowSocket()) {
            sender.attach(socket);
            List<Integer> expected = new ArrayList<>();
            for (int i = 0; i < 2000; i++) {
                AudioDelivery delivery = submit(sender, i, true);
                if (i == 0) assertTrue(socket.started.await(2, TimeUnit.SECONDS));
                if (i < UdpSender.AUDIO_LIMIT) expected.add(i);
                else assertFalse(delivery.active());
            }
            submit(sender, 99, false);
            expected.add(99);
            socket.release.countDown();
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (socket.writes.size() < expected.size() && System.nanoTime() < until) Thread.sleep(5);
            sender.detach(true);
            assertEquals(expected, socket.writes);
        }
    }

    @Test public void queuedAudioCannotFollowAReplacementSocket() throws Exception {
        UdpSender sender = new UdpSender();
        try (SlowSocket old = new SlowSocket(); SlowSocket next = new SlowSocket()) {
            sender.attach(old);
            submit(sender, 1, true);
            assertTrue(old.started.await(2, TimeUnit.SECONDS));
            AudioDelivery stale = submit(sender, 2, true);
            sender.detach(false);
            sender.attach(next);
            next.release.countDown();
            AudioDelivery current = submit(sender, 3, true);
            old.release.countDown();
            assertTrue(next.started.await(2, TimeUnit.SECONDS));
            sender.detach(true);
            assertEquals(Arrays.asList(1), old.writes);
            assertEquals(Arrays.asList(3), next.writes);
            assertFalse(stale.complete());
            assertTrue(current.complete());
        }
    }

    @Test public void failedBindAllowsRetryAndReopenOnTheSamePort() throws Exception {
        DatagramSocket busy = new DatagramSocket(0);
        int port = busy.getLocalPort();
        RadioUdpClient flex = new RadioUdpClient(port);
        IcomUdpClient icom = new IcomUdpClient(port);
        try {
            assertThrows(SocketException.class, () -> flex.setActivated(true));
            assertThrows(SocketException.class, () -> icom.setActivated(true));
            assertFalse(flex.isActivated());
            assertFalse(icom.isActivated());
            busy.close();
            for (int attempt = 0; attempt < 2; attempt++) {
                flex.setActivated(true);
                assertEquals(port, flex.getPort());
                flex.setActivated(false);
                icom.setActivated(true);
                assertEquals(port, icom.getLocalPort());
                icom.setActivated(false);
            }
        } finally {
            busy.close();
            flex.setActivated(false);
            icom.setActivated(false);
        }
    }
}
