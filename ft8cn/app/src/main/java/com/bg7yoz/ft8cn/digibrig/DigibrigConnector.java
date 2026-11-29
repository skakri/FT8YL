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
    private final Runnable onSessionLost;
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
                              int baud, AudioListener audioListener, Runnable onAuthenticated, Runnable onSessionLost) {
        super(controlMode);
        this.address = address;
        this.certificate = certificate.clone();
        this.token = token;
        this.baud = baud;
        this.audioListener = audioListener;
        this.onAuthenticated = onAuthenticated;
        this.onSessionLost = onSessionLost;
    }

    @Override public void connect() {
        if (!started.compareAndSet(false, true)) return;
        active.set(true);
        playout.scheduleAtFixedRate(() -> {
            long session = handle;
            if (session != 0) renderAudio(session);
        }, 0, 10, TimeUnit.MILLISECONDS);
        new Thread(this::connectLoop, "digibrig-connect").start();
    }

    private void connectLoop() {
        long retryMillis = 1000;
        while (active.get()) {
            long opened = 0;
            try {
                opened = DigibrigNative.connect(address, certificate, token);
                synchronized (this) {
                    if (!active.get()) { DigibrigNative.close(opened); return; }
                    handle = opened;
                }
                DigibrigNative.setBaud(opened, baud);
                if (active.get() && onAuthenticated != null) onAuthenticated.run();
                final long session = opened;
                synchronized (this) {
                    if (!active.get() || handle != session) continue;
                    startReader("digibrig-cat", () -> readSerial(session));
                    startReader("digibrig-audio", () -> readAudio(session));
                    android.util.Log.i(TAG, "Authenticated Digibrig session established");
                    getOnConnectorStateChanged().onConnected();
                    retryMillis = 1000;
                    while (active.get() && handle == session) wait();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException error) {
                if (opened != 0) failSession(opened, error);
                else if (active.get()) android.util.Log.w(TAG, "Digibrig reconnect failed: " + error.getMessage());
            }
            synchronized (this) {
                if (!active.get()) break;
                try { wait(retryMillis); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            }
            retryMillis = Math.min(retryMillis * 2, 30000);
        }
    }

    private void startReader(String name, Runnable work) {
        new Thread(work, name).start();
    }

    private void readSerial(long session) {
        try {
            while (active.get() && handle == session) {
                byte[] data = DigibrigNative.readSerial(session);
                civGuard.receive(data);
                OnConnectReceiveData receiver = getOnConnectReceiveData();
                if (active.get() && handle == session && receiver != null) receiver.onData(data);
            }
        } catch (IOException | RuntimeException error) {
            failSession(session, error);
        }
    }

    private void readAudio(long session) {
        try {
            boolean first = true;
            while (active.get() && handle == session) {
                DigibrigNative.bufferAudio(session);
                if (first) {
                    android.util.Log.i(TAG, "Receiving Digibrig audio datagrams");
                    first = false;
                }
            }
        } catch (IOException | RuntimeException error) {
            failSession(session, error);
        }
    }

    private void renderAudio(long session) {
        if (!active.get() || handle != session) return;
        try {
            float[] samples = DigibrigNative.renderAudio(session);
            // Keep decoder timing continuous without feeding it TX leakage.
            if (com.bg7yoz.ft8cn.GeneralVariables.ft8TransmitSignal != null
                    && com.bg7yoz.ft8cn.GeneralVariables.ft8TransmitSignal.isTransmitAudioActive())
                java.util.Arrays.fill(samples, 0f);
            if (active.get() && handle == session && audioListener != null) audioListener.onAudioFrame(samples);
        } catch (IOException | RuntimeException error) {
            failSession(session, error);
        }
    }

    @Override protected void onSendData(byte[] data) {
        byte[] copy = data.clone();
        long session = handle;
        enqueue(sender, session, () -> DigibrigNative.sendSerial(session, copy));
    }

    public void sendAudioFrame(byte[] pcm) {
        byte[] copy = pcm.clone();
        long session = handle;
        enqueue(audioSender, session, () -> DigibrigNative.sendAudio(session, copy));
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
        // This worker paces a 10 ms audio stream; avoid normal background
        // scheduling delays, especially while the activity is not visible.
        int previousPriority = android.os.Process.getThreadPriority(android.os.Process.myTid());
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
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
        } finally {
            android.os.Process.setThreadPriority(previousPriority);
        }
    }

    private interface SendOperation { void run() throws IOException; }

    private void enqueue(ThreadPoolExecutor executor, long session, SendOperation operation) {
        if (!active.get() || session == 0) return;
        try {
            executor.execute(() -> {
                if (!active.get() || handle != session) return;
                try { operation.run(); } catch (IOException | RuntimeException error) { failSession(session, error); }
            });
        } catch (RejectedExecutionException error) {
            failSession(session, new IOException("Digibrig send queue is full", error));
        }
    }

    @Override public void disconnect() {
        if (!active.compareAndSet(true, false)) return;
        long closing;
        synchronized (this) {
            closing = handle;
            handle = 0;
            if (onSessionLost != null) onSessionLost.run();
            notifyAll();
        }
        sender.shutdownNow();
        audioSender.shutdownNow();
        playout.shutdownNow();
        if (closing != 0) {
            try { DigibrigNative.close(closing); } catch (IOException ignored) { }
        }
        getOnConnectorStateChanged().onDisconnected();
    }

    private void failSession(long session, Exception error) {
        synchronized (this) {
            if (!active.get() || session == 0 || handle != session) return;
            handle = 0;
            sender.getQueue().clear();
            audioSender.getQueue().clear();
            if (onSessionLost != null) onSessionLost.run();
            getOnConnectorStateChanged().onDisconnected();
            notifyAll();
        }
        android.util.Log.w(TAG, "Digibrig disconnected; reconnecting: " + error.getMessage());
        try { DigibrigNative.close(session); } catch (IOException ignored) { }
    }
}
