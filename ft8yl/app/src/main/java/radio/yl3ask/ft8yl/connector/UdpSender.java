package radio.yl3ask.ft8yl.connector;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Serial socket writes. Audio cannot fill the queue with a slot's worth of late samples. */
public final class UdpSender {
    // Includes the in-flight write. Control packets (including PTT release) retain their FIFO path.
    static final int AUDIO_LIMIT = 8;
    private final Semaphore audio = new Semaphore(AUDIO_LIMIT);
    private final ThreadPoolExecutor writer = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "radio-udp-send"));
    private volatile DatagramSocket current;

    public UdpSender() {
        writer.allowCoreThreadTimeOut(true);
    }

    public void attach(DatagramSocket socket) { current = socket; }

    /** Capture the socket at submission. A reconnect cannot redirect even a queued write. */
    public void send(DatagramPacket packet, boolean isAudio, AudioDelivery delivery, Consumer<IOException> failed) {
        DatagramSocket socket = current;
        if (socket == null || (delivery != null && !delivery.active())) return;
        if (isAudio && !audio.tryAcquire()) {
            if (delivery != null) delivery.cancel();
            return;
        }
        writer.execute(() -> {
            try {
                if (isAudio && (socket != current || (delivery != null && !delivery.active()))) return;
                socket.send(packet);
                if (delivery != null) delivery.packetSent();
            } catch (IOException error) {
                if (socket == current) failed.accept(error);
            } finally {
                if (isAudio) audio.release();
            }
        });
    }

    /** Retire pending audio immediately. Icom allows a short drain for previously queued control. */
    public void detach(boolean drainControl) {
        current = null;
        if (drainControl) {
            try {
                writer.submit(() -> {}).get(300, TimeUnit.MILLISECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
                // The caller closes the old socket even if the worker is still blocked.
            }
        }
    }
}
