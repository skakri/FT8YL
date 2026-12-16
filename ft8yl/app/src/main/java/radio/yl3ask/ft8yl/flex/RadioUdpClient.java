package radio.yl3ask.ft8yl.flex;

/**
 * Simple UDP wrapper for data streams
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.connector.UdpSender;
import android.util.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RadioUdpClient {
    private static final String TAG = "RadioUdpSocket";
    private final int MAX_BUFFER_SIZE = 1024*4;
    private volatile DatagramSocket sendSocket;
    private int port;
    private volatile boolean activated;
    private OnUdpEvents onUdpEvents = null;
    private final UdpSender sender = new UdpSender();
    private final ExecutorService receiveThreadPool = Executors.newCachedThreadPool();

    public RadioUdpClient(int port) {
        this.port = port;
    }

    public synchronized void sendData(byte[] data, String ip, int port) throws UnknownHostException {
        send(data, ip, port, false, null);
    }

    /** Audio includes uncounted silence packets. */
    public synchronized void sendData(byte[] data, String ip, int port, AudioDelivery delivery)
            throws UnknownHostException {
        send(data, ip, port, true, delivery);
    }

    private void send(byte[] data, String ip, int port, boolean audio, AudioDelivery delivery)
            throws UnknownHostException {
        if (!activated) return;
        DatagramPacket packet = new DatagramPacket(data, data.length, InetAddress.getByName(ip), port);
        sender.send(packet, audio, delivery, error -> {
            Log.e(TAG, "UDP send failed: " + error.getMessage());
        });
    }

    public boolean isActivated() {
        return activated;
    }

    public synchronized void setActivated(boolean enable) throws SocketException {
        if (activated == enable) return;
        if (enable) {
            sendSocket = new DatagramSocket(port);
            sender.attach(sendSocket);
            activated = true;
            receiveData();
        } else {
            activated = false;
            sender.detach(false);
            sendSocket.close();
            sendSocket = null;
        }
    }

    private void receiveData() {
        DatagramSocket socket = sendSocket;
        receiveThreadPool.execute(() -> {
            while (activated && socket == sendSocket && !socket.isClosed()) {
                byte[] data = new byte[MAX_BUFFER_SIZE];
                DatagramPacket packet = new DatagramPacket(data, data.length);
                try {
                    socket.receive(packet);
                    OnUdpEvents listener = onUdpEvents;
                    if (listener != null && activated && socket == sendSocket)
                        listener.OnReceiveData(socket, packet, Arrays.copyOf(data, packet.getLength()));
                } catch (IOException error) {
                    if (!socket.isClosed()) Log.e(TAG, "UDP receive failed: " + error.getMessage());
                }
            }
        });
    }

    public void setOnUdpEvents(OnUdpEvents onUdpEvents) {
        this.onUdpEvents = onUdpEvents;
    }

    public interface OnUdpEvents {
        void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data);
    }

    public int getPort() {
        DatagramSocket socket = sendSocket;
        return socket == null ? 0 : socket.getLocalPort();
    }
}
