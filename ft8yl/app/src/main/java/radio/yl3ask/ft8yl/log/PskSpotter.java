package radio.yl3ask.ft8yl.log;

import radio.yl3ask.ft8yl.settings.Settings;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import android.util.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.database.DatabaseOpr;

/** One session's spot batches and UDP retries. Network I/O never holds the batch lock. */
public final class PskSpotter implements AutoCloseable {
    interface Sender { void send(byte[] packet) throws IOException; }

    private static final String TAG = "PskSpotter";
    private static final int MAX_PENDING_PACKETS = 256; // 128 KiB of payload during an outage
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1,
            task -> new Thread(task, "ft8yl-psk"));
    private final Sender sender;
    private final ArrayDeque<byte[]> pending = new ArrayDeque<>();
    private ScheduledFuture<?> flush, delivery;
    private PSKReporter packet;
    private boolean enabled;
    private int retrySeconds = 2;

    public PskSpotter() {
        this(data -> {
            InetAddress address = InetAddress.getByName("report.pskreporter.info");
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.send(new DatagramPacket(data, data.length, address, 4739));
            }
        });
    }

    PskSpotter(Sender sender) {
        this.sender = sender;
        worker.setRemoveOnCancelPolicy(true);
    }

    public synchronized void setEnabled(boolean enabled) {
        this.enabled = enabled && !worker.isShutdown();
        if (this.enabled) return;
        packet = null;
        pending.clear();
        if (flush != null) flush.cancel(false);
        if (delivery != null) delivery.cancel(false);
        flush = delivery = null;
        retrySeconds = 2;
    }

    public void report(List<Ft8Message> messages, boolean ft4, DatabaseOpr db) {
        report(messages, ft4, db, preferences());
    }

    public void report(List<Ft8Message> messages, boolean ft4, DatabaseOpr db, Settings snapshot) {
        final PSKReporter batch;
        final boolean first;
        try {
            synchronized (this) {
                if (!enabled) return;
                String call = snapshot.myCallsign;
                if (call.isEmpty()) return;
                String grid = snapshot.displayGrid();
                String antenna = snapshot.antenna;
                String software = GeneralVariables.APP_NAME + " " + GeneralVariables.VERSION + " " + snapshot.rigName;
                first = packet == null || !packet.matches(call, grid, antenna, software);
                if (first) {
                    PSKReporter next = new PSKReporter(call, grid, antenna, software);
                    enqueuePacket();
                    packet = next;
                }
                batch = packet;
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Cannot initialize receiver metadata", error);
            return;
        }

        long seconds = System.currentTimeMillis() / 1000;
        String mode = ft4 ? "FT4" : "FT8";
        for (Ft8Message message : messages) {
            try {
                String call = message.getCallsignFrom();
                int snr = message.snr;
                if (call.isEmpty() || GeneralVariables.checkIsMyCallsign(call, snapshot.myCallsign)
                        || snr < Byte.MIN_VALUE || snr > Byte.MAX_VALUE) continue;
                String grid = message.getMaidenheadGrid(db);
                int hz = (int) message.band + (int) message.freq_hz;
                synchronized (this) {
                    if (packet != batch) return;
                    if (!batch.append(call, snr, hz, seconds, mode, grid)) {
                        enqueuePacket();
                        batch.append(call, snr, hz, seconds, mode, grid);
                    }
                }
            } catch (RuntimeException error) {
                Log.w(TAG, "Skipping invalid spot", error);
            }
        }
        synchronized (this) {
            if (packet != batch) return;
            if (batch.isEmpty()) {
                // A first batch containing only our own calls must not delay the first real spot.
                if (first) packet = null;
                return;
            }
            if (first) enqueuePacket();
            else if (flush == null) {
                flush = worker.schedule(() -> {
                    synchronized (this) {
                        if (packet == batch) enqueuePacket();
                    }
                }, 5, TimeUnit.MINUTES);
            }
        }
    }

    private void enqueuePacket() {
        if (packet == null || packet.isEmpty()) return;
        if (flush != null) flush.cancel(false);
        flush = null;
        // Bound memory during an outage. Keep the in-flight head stable for retry.
        if (pending.size() >= MAX_PENDING_PACKETS) {
            byte[] active = pending.removeFirst();
            pending.removeFirst();
            pending.addFirst(active);
        }
        pending.addLast(packet.finish());
        if (delivery == null) scheduleDelivery(0);
    }

    private void scheduleDelivery(int delaySeconds) {
        byte[] data = pending.getFirst();
        delivery = worker.schedule(() -> deliver(data), delaySeconds, TimeUnit.SECONDS);
    }

    private void deliver(byte[] data) {
        synchronized (this) {
            if (pending.peekFirst() != data) return;
        }
        try {
            sender.send(data);
        } catch (IOException | RuntimeException error) {
            synchronized (this) {
                if (pending.peekFirst() != data) return;
                Log.w(TAG, "Report failed, retrying in " + retrySeconds + " s", error);
                scheduleDelivery(retrySeconds);
                retrySeconds = Math.min(600, retrySeconds * 2);
            }
            return;
        }
        synchronized (this) {
            if (pending.peekFirst() != data) return;
            pending.removeFirst();
            delivery = null;
            retrySeconds = 2;
            if (!pending.isEmpty()) scheduleDelivery(0);
        }
    }

    @Override public synchronized void close() {
        setEnabled(false);
        worker.shutdownNow();
    }
}
