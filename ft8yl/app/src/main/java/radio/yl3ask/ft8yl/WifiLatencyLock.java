package radio.yl3ask.ft8yl;

import android.content.Context;
import android.net.wifi.WifiManager;

/**
 * Keeps the phone's Wi-Fi out of power saving while a network radio is connected. Power saving
 * holds packets until the next beacon, adding up to about 100 ms to every CAT round trip.
 * Low latency applies while the app is in the foreground with the screen on; high performance
 * also covers the background where the platform still honours it.
 */
final class WifiLatencyLock {
    private static WifiManager.WifiLock lowLatency, highPerformance;

    private WifiLatencyLock() {}

    @SuppressWarnings("deprecation") // WIFI_MODE_FULL_HIGH_PERF is the only background mode
    static synchronized void hold(Context context) {
        if (lowLatency != null) return;
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifi == null) return;
        lowLatency = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "FT8YL radio link");
        highPerformance = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FT8YL radio link background");
        lowLatency.setReferenceCounted(false);
        highPerformance.setReferenceCounted(false);
        lowLatency.acquire();
        highPerformance.acquire();
    }

    static synchronized void release() {
        if (lowLatency == null) return;
        lowLatency.release();
        highPerformance.release();
        lowLatency = highPerformance = null;
    }
}
