package radio.yl3ask.ft8yl;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;

/**
 * Held while a network radio is connected: its audio and CAT arrive over Wi-Fi in real time.
 *
 * <p>The wake lock keeps the CPU running with the screen off. Without it the phone slept for
 * seconds, the queued receive audio then arrived as one burst more than 3 s ahead of playback,
 * the buffer resynced and dropped it, and the rest of the slot was shifted so nothing decoded.
 *
 * <p>The Wi-Fi locks keep the phone's Wi-Fi out of power saving, which held packets until the next
 * beacon and added up to about 100 ms to every CAT round trip. Low latency applies while the app
 * is in the foreground with the screen on; high performance also covers the background where the
 * platform still honours it.
 */
final class RadioLinkLocks {
    private static PowerManager.WakeLock cpu;
    private static WifiManager.WifiLock lowLatency, highPerformance;

    private RadioLinkLocks() {}

    @SuppressWarnings({"deprecation", "WakelockTimeout"}) // held for the whole radio connection
    static synchronized void hold(Context context) {
        if (cpu != null) return;
        Context app = context.getApplicationContext();
        PowerManager power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        cpu = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FT8YL:radio link");
        cpu.setReferenceCounted(false);
        cpu.acquire();
        WifiManager wifi = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        if (wifi == null) return;
        lowLatency = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "FT8YL radio link");
        highPerformance = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FT8YL radio link background");
        lowLatency.setReferenceCounted(false);
        highPerformance.setReferenceCounted(false);
        lowLatency.acquire();
        highPerformance.acquire();
    }

    static synchronized void release() {
        if (cpu == null) return;
        cpu.release();
        cpu = null;
        if (lowLatency == null) return;
        lowLatency.release();
        highPerformance.release();
        lowLatency = highPerformance = null;
    }
}
