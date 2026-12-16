package radio.yl3ask.ft8yl.flex;
/**
 * Thin TCP wrapper for Flex command operations
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RadioTcpClient {
    private static final String TAG = "RadioTcpClient";
    private String ip;
    private int port;
    public static final int MAX_BUFFER_SIZE=1024 * 32;

    // One writer thread: commands go out whole and in order (PTT off must not be lost or reordered).
    private final ExecutorService sendByteThreadPool = Executors.newSingleThreadExecutor();

    private volatile Connection current;
    private OnDataReceiveListener onDataReceiveListener;

    public boolean isConnect() {
        Connection link = current;
        return link != null && link.socket.isConnected() && !link.socket.isClosed();
    }

    public synchronized void connect(String ip, int port) {
        disconnect();
        this.ip = ip;
        this.port = port;
        current = new Connection(ip, port, onDataReceiveListener);
        current.start();
    }

    public synchronized void disconnect() {
        Connection link = current;
        if (link == null) return;
        current = null;
        // Let queued commands, including PTT off, reach the original socket.
        try { sendByteThreadPool.submit(() -> { }).get(500, java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) { }
        link.closeSocket();
    }

    /** A reader keeps its own socket and listener even if the same radio reconnects. */
    private final class Connection extends Thread {
        final Socket socket = new Socket();
        final String host;
        final int remotePort;
        final OnDataReceiveListener listener;

        Connection(String host, int port, OnDataReceiveListener listener) {
            this.host = host;
            this.remotePort = port;
            this.listener = listener;
        }

        void closeSocket() {
            try { socket.close(); }
            catch (IOException error) { Log.w(TAG, "Closing Flex TCP socket", error); }
        }

        @Override public void run() {
            boolean connected = false;
            try {
                socket.connect(new InetSocketAddress(host, remotePort));
                InputStream input = socket.getInputStream();
                if (current != this) return;
                connected = true;
                if (listener != null) listener.onConnectSuccess();
                byte[] buffer = new byte[MAX_BUFFER_SIZE];
                while (current == this) {
                    int size = input.read(buffer);
                    if (size < 0) break;
                    if (listener != null && current == this)
                        listener.onDataReceive(Arrays.copyOf(buffer, size));
                }
            } catch (IOException | IllegalArgumentException error) {
                if (current == this) Log.e(TAG, "Flex TCP connection failed", error);
            } finally {
                closeSocket();
                if (current == this && listener != null) {
                    if (connected) listener.onConnectionClosed();
                    else listener.onConnectFail();
                }
            }
        }
    }

    public void sendByte(byte[] data) {
        Connection link = current;
        if (data == null || link == null) return;
        sendByteThreadPool.execute(() -> {
            try {
                OutputStream out = link.socket.getOutputStream();
                out.write(data);
                out.flush();
            } catch (IOException error) {
                Log.e(TAG, "Flex TCP send failed", error);
                link.closeSocket(); // Wake the reader, which reports the loss once.
            }
        });
    }

    public interface OnDataReceiveListener {
        void onConnectSuccess();

        void onConnectFail();

        void onDataReceive(byte[] buffer);
        void onConnectionClosed();
    }

    public void setOnDataReceiveListener(
            OnDataReceiveListener dataReceiveListener) {
        onDataReceiveListener = dataReceiveListener;
    }

    public String getIp() {
        return ip;
    }

    public int getPort() {
        return port;
    }
}
