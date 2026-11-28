package com.bg7yoz.ft8cn.digibrig;

import com.bg7yoz.ft8cn.connector.BaseRigConnector;
import com.bg7yoz.ft8cn.rigs.OnConnectReceiveData;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Digibrig CAT and PCM transport. Audio still needs playout and sample-rate conversion. */
public final class DigibrigConnector extends BaseRigConnector {
    private static final String TAG = "Digibrig";
    public interface AudioListener {
        /** One 10 ms block of 12 kHz mono float audio for the FT8 decoder. */
        void onAudioFrame(float[] pcm);
    }

    private final String address;
    private final byte[] certificate;
    private final String token;
    private final int baud;
    private final AudioListener audioListener;
    private final Runnable onAuthenticated;
    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicBoolean started = new AtomicBoolean();
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), new ThreadPoolExecutor.AbortPolicy());
    private final ThreadPoolExecutor audioSender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledExecutorService playout = Executors.newSingleThreadScheduledExecutor();
    private volatile long handle;
    private final CivTransmitGuard civGuard = new CivTransmitGuard();

    public DigibrigConnector(int controlMode, String address, byte[] certificate, String token,
                              int baud, AudioListener audioListener, Runnable onAuthenticated) {
        super(controlMode);
        this.address = address;
        this.certificate = certificate.clone();
        this.token = token;
        this.baud = baud;
        this.audioListener = audioListener;
        this.onAuthenticated = onAuthenticated;
    }

    @Override public void connect() {
        if (!started.compareAndSet(false, true)) return;
        active.set(true);
        Thread thread = new Thread(() -> {
            try {
                long opened = DigibrigNative.connect(address, certificate, token);
                synchronized (this) {
                    if (!active.get()) {
                        DigibrigNative.close(opened);
                        return;
                    }
                    handle = opened;
                }
                DigibrigNative.setBaud(opened, baud);
                if (active.get() && onAuthenticated != null) onAuthenticated.run();
                synchronized (this) {
                    if (!active.get()) return;
                    android.util.Log.i(TAG, "Authenticated Digibrig session established");
                    getOnConnectorStateChanged().onConnected();
                }
                startReader("digibrig-cat", () -> readSerial(opened));
                startReader("digibrig-audio", () -> readAudio(opened));
                playout.scheduleAtFixedRate(() -> renderAudio(opened), 0, 10, TimeUnit.MILLISECONDS);
            } catch (IOException | RuntimeException error) {
                fail(error);
            }
        }, "digibrig-connect");
        thread.start();
    }

    private void startReader(String name, Runnable work) {
        new Thread(work, name).start();
    }

    private void readSerial(long session) {
        try {
            while (active.get()) {
                byte[] data = DigibrigNative.readSerial(session);
                civGuard.receive(data);
                OnConnectReceiveData receiver = getOnConnectReceiveData();
                if (active.get() && receiver != null) receiver.onData(data);
            }
        } catch (IOException | RuntimeException error) {
            fail(error);
        }
    }

    private void readAudio(long session) {
        try {
            boolean first = true;
            while (active.get()) {
                DigibrigNative.bufferAudio(session);
                if (first) {
                    android.util.Log.i(TAG, "Receiving Digibrig audio datagrams");
                    first = false;
                }
            }
        } catch (IOException | RuntimeException error) {
            fail(error);
        }
    }

    private void renderAudio(long session) {
        if (!active.get()) return;
        try {
            float[] samples = DigibrigNative.renderAudio(session);
            if (active.get() && audioListener != null) audioListener.onAudioFrame(samples);
        } catch (IOException | RuntimeException error) {
            fail(error);
        }
    }

    @Override protected void onSendData(byte[] data) {
        byte[] copy = data.clone();
        enqueue(sender, () -> DigibrigNative.sendSerial(handle, copy));
    }

    public void sendAudioFrame(byte[] pcm) {
        byte[] copy = pcm.clone();
        enqueue(audioSender, () -> DigibrigNative.sendAudio(handle, copy));
    }

    public long verifyTransmitFrequency(int address, long expectedHz) throws IOException {
        final long session = handle;
        if (!active.get() || session == 0) throw new IOException("Digibrig is not connected");
        return civGuard.verify(bytes -> {
            if (!active.get()) throw new IOException("Digibrig disconnected");
            DigibrigNative.sendSerial(session, bytes);
        }, address, expectedHz);
    }

    /** Send 48 kHz mono samples on a worker thread using guarded CAT PTT. */
    public void transmitAudio(float[] samples, float gain, int pttDelayMillis,
                              byte[] on, byte[] off) throws IOException {
        final long session = handle;
        if (!active.get() || session == 0) throw new IOException("Digibrig is not connected");
        TransmitAudio.send(samples, gain, pttDelayMillis, on, off, new TransmitAudio.Sink() {
            @Override public boolean hasWatchdog() throws IOException {
                return active.get() && DigibrigNative.supportsCatPtt(session);
            }
            @Override public void key(byte[] key, byte[] release) throws IOException {
                if (!active.get()) throw new IOException("Digibrig disconnected");
                DigibrigNative.startCatPtt(session, key, release);
            }
            @Override public void send(byte[] pcm) throws IOException {
                if (!active.get()) throw new IOException("Digibrig disconnected");
                DigibrigNative.sendAudio(session, pcm);
            }
            @Override public void unkey() throws IOException {
                DigibrigNative.stopCatPtt(session);
            }
        });
    }

    private interface SendOperation { void run() throws IOException; }

    private void enqueue(ThreadPoolExecutor executor, SendOperation operation) {
        if (!active.get() || handle == 0) return;
        try {
            executor.execute(() -> {
                if (!active.get()) return;
                try { operation.run(); } catch (IOException | RuntimeException error) { fail(error); }
            });
        } catch (RejectedExecutionException error) {
            fail(new IOException("Digibrig send queue is full", error));
        }
    }

    @Override public void disconnect() { stop(null); }

    private void fail(Exception error) {
        if (active.get()) android.util.Log.w(TAG, "Digibrig session failed: " + error.getMessage());
        stop(error);
    }

    private void stop(Exception error) {
        if (!active.compareAndSet(true, false)) return;
        long closing;
        synchronized (this) {
            closing = handle;
            handle = 0;
        }
        sender.shutdownNow();
        audioSender.shutdownNow();
        playout.shutdownNow();
        if (closing != 0) {
            try { DigibrigNative.close(closing); } catch (IOException ignored) { }
        }
        if (error == null) getOnConnectorStateChanged().onDisconnected();
        else getOnConnectorStateChanged().onRunError(error.getMessage());
    }
}
