package radio.yl3ask.ft8yl.digibrig;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded Android DNS-SD lookup. Discovered addresses are not trusted credentials. */
public final class DigibrigDiscovery implements AutoCloseable {
    private static final String TAG = "DigibrigDiscovery";
    private static final String SERVICE_TYPE = "_digibrig._udp.";
    private static final long TIMEOUT_MS = 5000;

    public interface Listener {
        void onFound(String[] addresses);
        void onError(String message);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    // All fields below are used only on the main thread.
    private final ArrayDeque<NsdServiceInfo> pending = new ArrayDeque<>();
    private final LinkedHashSet<String> candidates = new LinkedHashSet<>();
    private NsdManager manager;
    private WifiManager.MulticastLock lock;
    private boolean resolving;
    private boolean discoveryStarted;
    private boolean finished;
    private final Runnable timeout = () -> finish(true, null);

    private final NsdManager.DiscoveryListener discoveryListener = new NsdManager.DiscoveryListener() {
        @Override public void onDiscoveryStarted(String type) {
            main.post(() -> {
                discoveryStarted = true;
                if (finished || closed.get()) stopDiscovery();
            });
        }
        @Override public void onServiceFound(NsdServiceInfo service) {
            main.post(() -> {
                if (finished || closed.get()) return;
                pending.add(service);
                resolveNext();
            });
        }
        @Override public void onServiceLost(NsdServiceInfo service) { }
        @Override public void onDiscoveryStopped(String type) { }
        @Override public void onStartDiscoveryFailed(String type, int errorCode) {
            main.post(() -> finish(true, "Discovery failed (" + errorCode + ")"));
        }
        @Override public void onStopDiscoveryFailed(String type, int errorCode) {
            Log.w(TAG, "Stopping discovery failed: " + errorCode);
        }
    };

    public DigibrigDiscovery(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        if (!started.compareAndSet(false, true) || closed.get()) return;
        main.post(() -> {
            if (closed.get()) return;
            try {
                manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
                if (manager == null) {
                    finish(true, "Network discovery is unavailable");
                    return;
                }
                WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
                if (wifi != null) {
                    lock = wifi.createMulticastLock("digibrig-discovery");
                    lock.setReferenceCounted(false);
                    lock.acquire();
                }
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
                main.postDelayed(timeout, TIMEOUT_MS);
            } catch (RuntimeException error) {
                Log.w(TAG, "Could not start discovery", error);
                finish(true, "Could not start network discovery");
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void resolveNext() {
        if (finished || closed.get() || resolving || pending.isEmpty()) return;
        NsdServiceInfo service = pending.removeFirst();
        resolving = true;
        try {
            manager.resolveService(service, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo info, int errorCode) {
                    main.post(() -> {
                        resolving = false;
                        Log.w(TAG, "Could not resolve discovered service: " + errorCode);
                        resolveNext();
                    });
                }
                @Override public void onServiceResolved(NsdServiceInfo info) {
                    main.post(() -> {
                        resolving = false;
                        if (finished || closed.get()) return;
                        InetAddress address = info.getHost();
                        int port = info.getPort();
                        if (address instanceof Inet4Address && !address.isAnyLocalAddress()
                                && !address.isMulticastAddress() && port > 0 && port <= 65535) {
                            candidates.add(address.getHostAddress() + ":" + port);
                            finish(true, null);
                        } else {
                            resolveNext();
                        }
                    });
                }
            });
        } catch (RuntimeException error) {
            resolving = false;
            Log.w(TAG, "Could not resolve discovered service", error);
            resolveNext();
        }
    }

    private void stopDiscovery() {
        if (manager == null || !discoveryStarted) return;
        discoveryStarted = false;
        try { manager.stopServiceDiscovery(discoveryListener); }
        catch (IllegalArgumentException error) { Log.w(TAG, "Discovery already stopped", error); }
    }

    private void finish(boolean notify, String error) {
        if (finished) return;
        finished = true;
        main.removeCallbacks(timeout);
        pending.clear();
        stopDiscovery();
        if (lock != null && lock.isHeld()) lock.release();
        lock = null;
        if (!notify || closed.get()) return;
        if (!candidates.isEmpty()) listener.onFound(candidates.toArray(new String[0]));
        else listener.onError(error == null ? "No Digibrig found" : error);
    }

    @Override public void close() {
        closed.set(true);
        main.post(() -> finish(false, null));
    }
}
