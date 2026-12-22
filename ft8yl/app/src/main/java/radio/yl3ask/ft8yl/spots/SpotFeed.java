package radio.yl3ask.ft8yl.spots;

import radio.yl3ask.ft8yl.RadioState;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.net.ssl.SSLSocketFactory;

import radio.yl3ask.ft8yl.settings.Settings;

/**
 * Live PSK Reporter spots from mqtt.pskreporter.info for the tracker map: who hears us, and where
 * senders in and around our grid square are heard, on the current band and mode. Following the
 * feed's terms: one connection, filtered to our callsign and grid, a client id naming the app and
 * callsign, a 60 s keepalive and gentle reconnects (5 s doubling to 2 minutes).
 *
 * <p>Owned by the radio session, so the last 15 minutes survive closing the map. It is connected
 * while the map shows spots and, if the user keeps it so, for the rest of the session too.
 */
public final class SpotFeed implements AutoCloseable {
    private static final String HOST = "mqtt.pskreporter.info";
    private static final int TLS_PORT = 1884, KEEPALIVE_S = 60;
    /** The broker answers each ping, so a longer silence means the connection is dead. */
    private static final int SILENCE_MS = 90_000;
    /** Lets typing a callsign or turning the dial finish before resubscribing. */
    private static final long SETTLE_MS = 2_000;
    private static final long PING_MS = 50_000, KEEP_MS = 15 * 60_000L;
    private static final long FIRST_RETRY_MS = 5_000, MAX_RETRY_MS = 120_000;
    private static final int MAX_SPOTS = 2_000;

    private Consumer<List<Spot>> listener; // the open map, on the main thread
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "psk-mqtt-write"));
    private final Map<Long, Spot> spots = new LinkedHashMap<>(); // by sequence number: copies dropped
    private final Runnable publish = this::publish;
    private final Runnable ping = this::schedulePing;
    private final Runnable apply = this::apply;
    private volatile boolean running;
    private volatile Thread reader;
    private volatile MqttClient client;
    private volatile List<String> topics = Collections.emptyList();

    /** The map showing the spots, or null when it closes. Main thread. */
    public void setListener(Consumer<List<Spot>> listener) {
        this.listener = listener;
        apply();
        publish();
    }

    /** Follows a changed band, mode, grid, callsign or setting. Main thread. */
    public void update() {
        main.removeCallbacks(apply);
        main.postDelayed(apply, SETTLE_MS);
    }

    @Override public void close() {
        listener = null;
        main.removeCallbacks(apply);
        main.removeCallbacks(publish);
        stop();
        writer.shutdown();
    }

    private void apply() {
        Settings settings = preferences();
        List<String> wanted = wantedTopics();
        if (settings.mapSpots && (listener != null || settings.keepSpots) && !wanted.isEmpty()) start(wanted);
        else stop();
    }

    private synchronized void start(List<String> wanted) {
        if (!wanted.equals(topics)) {
            List<String> old = topics;
            topics = wanted;
            synchronized (spots) { spots.clear(); }
            main.post(publish);
            MqttClient c = client;
            if (c != null) {
                writer.execute(() -> {
                    try {
                        c.unsubscribe(old);
                        c.subscribe(wanted);
                    } catch (IOException e) {
                        closeQuietly(c);
                    }
                });
            }
        }
        if (running) return;
        running = true;
        reader = new Thread(this::run, "psk-mqtt");
        reader.start();
        main.postDelayed(ping, PING_MS);
    }

    private synchronized void stop() {
        if (!running) return;
        running = false;
        main.removeCallbacks(ping);
        MqttClient c = client;
        if (c != null) writer.execute(() -> closeQuietly(c));
        if (reader != null) reader.interrupt();
        reader = null;
    }

    private static List<String> wantedTopics() {
        RadioState state = RadioState.current();
        String mode = state.isFT4 ? "FT4" : "FT8";
        return PskTopics.forUser(PskTopics.band(state.band), mode,
                preferences().myCallsign, preferences().myMaidenheadGrid);
    }

    private void run() {
        long retry = FIRST_RETRY_MS;
        Thread self = Thread.currentThread();
        while (running && reader == self) {
            MqttClient c = null;
            try {
                Socket socket = SSLSocketFactory.getDefault().createSocket();
                socket.connect(new InetSocketAddress(HOST, TLS_PORT), 15_000);
                socket.setSoTimeout(SILENCE_MS);
                c = MqttClient.connect(socket, clientId(), KEEPALIVE_S);
                client = c;
                if (!running || reader != self) break; // stopped while connecting: the finally closes it
                c.subscribe(topics);
                retry = FIRST_RETRY_MS;
                c.readLoop(this::onMessage);
            } catch (IOException | RuntimeException e) {
                android.util.Log.i("SpotFeed", "PSK Reporter feed: " + e.getMessage());
            } finally {
                // Only our own connection: after a quick stop and start a newer reader owns the field.
                synchronized (this) { if (client == c) client = null; }
                if (c != null) closeQuietly(c);
            }
            if (!running || reader != self) break;
            try {
                Thread.sleep(retry);
            } catch (InterruptedException e) {
                break;
            }
            retry = Math.min(MAX_RETRY_MS, retry * 2);
        }
    }

    /** "FT8YL-callsign-random", as the feed asks: the program, a contact, unique per connection. */
    private static String clientId() {
        String call = preferences().myCallsign == null ? "" : preferences().myCallsign
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", ".");
        return "FT8YL-" + (call.isEmpty() ? "NOCALL" : call) + "-"
                + Long.toHexString(Double.doubleToLongBits(Math.random())).substring(0, 8);
    }

    private void onMessage(String topic, byte[] payload) {
        Spot spot = Spot.parse(new String(payload, StandardCharsets.UTF_8));
        if (spot == null) return;
        synchronized (spots) {
            spots.put(spot.sequence, spot);
            while (spots.size() > MAX_SPOTS) spots.remove(spots.keySet().iterator().next());
        }
        main.removeCallbacks(publish);
        main.postDelayed(publish, 500); // batch bursts into one redraw
    }

    private void publish() {
        long oldest = System.currentTimeMillis() / 1000 - KEEP_MS / 1000;
        List<Spot> recent = new ArrayList<>();
        synchronized (spots) {
            spots.values().removeIf(s -> s.time < oldest);
            recent.addAll(spots.values());
        }
        if (listener != null) listener.accept(recent);
    }

    private void schedulePing() {
        MqttClient c = client;
        if (c != null) {
            writer.execute(() -> {
                try {
                    c.ping();
                } catch (IOException e) {
                    closeQuietly(c);
                }
            });
        }
        publish(); // also lets old spots fade out
        if (running) main.postDelayed(ping, PING_MS);
    }

    private static void closeQuietly(MqttClient c) {
        try {
            c.close();
        } catch (IOException ignored) {
            // already gone
        }
    }
}
