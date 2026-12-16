package radio.yl3ask.ft8yl.icom;

/**
 * Thin UDP protocol wrapper
 *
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
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class IcomUdpClient {
    private static final String TAG = "RadioUdpSocket";


    private final int MAX_BUFFER_SIZE = 1024 * 2;
    private volatile DatagramSocket sendSocket;
    //private int remotePort;
    private int localPort = -1;
    private volatile boolean activated;
    private OnUdpEvents onUdpEvents = null;
    private final ExecutorService doReceiveThreadPool = Executors.newCachedThreadPool();
    private final UdpSender sender = new UdpSender();

    public IcomUdpClient() {//Random local port
        localPort = -1;
    }

    public IcomUdpClient(int localPort) {//If localPort==-1, use a random local port
        this.localPort = localPort;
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
            if (onUdpEvents != null) onUdpEvents.OnUdpSendIOException(error);
        });
    }

    public boolean isActivated() {
        return activated;
    }

    public synchronized void setActivated(boolean enable) throws SocketException {
        if (activated == enable) return;
        if (enable) {
            DatagramSocket socket = new DatagramSocket(null);
            try {
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(localPort < 0 ? 0 : localPort));
            } catch (SocketException | RuntimeException error) {
                socket.close();
                throw error;
            }
            localPort = socket.getLocalPort();
            sendSocket = socket;
            sender.attach(sendSocket);
            activated = true;
            receiveData();
        } else {
            activated = false;
            sender.detach(true);
            sendSocket.close();
            sendSocket = null;
        }
    }

    private void receiveData() {
        DatagramSocket socket = sendSocket;
        doReceiveThreadPool.execute(() -> {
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

        void OnUdpSendIOException(IOException e);
    }

    public int getLocalPort() {
        DatagramSocket socket = sendSocket;
        return socket == null ? 0 : socket.getLocalPort();
    }

    public String getLocalIp() {
        DatagramSocket socket = sendSocket;
        InetAddress local = socket == null ? null : socket.getLocalAddress();
        return local == null ? "127.0.0.1" : local.toString();
    }

    public DatagramSocket getSendSocket() {
        return sendSocket;
    }


}
