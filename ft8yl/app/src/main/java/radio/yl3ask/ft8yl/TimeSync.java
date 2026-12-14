package radio.yl3ask.ft8yl;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.annotation.MainThread;
import androidx.core.app.ActivityCompat;
import java.io.IOException;
import java.net.DatagramSocket;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import radio.yl3ask.ft8yl.maidenhead.LatLng;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.timer.GprmcUdpReceiver;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ToastMessage;

/** Race a phone GPS fix against GPRMC, falling back to NTP. One attempt per session at a time. */
@MainThread
final class TimeSync implements AutoCloseable {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IntConsumer restartTimers, offsetChanged;
    private final Consumer<String> rigTime, saveGrid;
    private Attempt active;

    TimeSync(IntConsumer restartTimers, IntConsumer offsetChanged,
             Consumer<String> rigTime, Consumer<String> saveGrid) {
        this.restartTimers = restartTimers;
        this.offsetChanged = offsetChanged;
        this.rigTime = rigTime;
        this.saveGrid = saveGrid;
    }

    void start(Context context, Activity activity, Runnable success, Consumer<String> error) {
        close();
        boolean allowed = ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!allowed) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        }
        LocationManager manager = context.getApplicationContext().getSystemService(LocationManager.class);
        active = new Attempt(manager, success, error);
        active.start(allowed && manager != null && manager.isProviderEnabled(LocationManager.GPS_PROVIDER));
    }

    @Override public void close() {
        Attempt previous = active;
        active = null;
        if (previous != null) previous.stopGps();
    }

    private final class Attempt implements LocationListener {
        private final LocationManager manager;
        private final Runnable success;
        private final Consumer<String> error;
        private final Runnable timeout = this::fallback;
        private boolean listening, ntp;
        private DatagramSocket socket;

        Attempt(LocationManager manager, Runnable success, Consumer<String> error) {
            this.manager = manager;
            this.success = success;
            this.error = error;
        }

        void start(boolean phoneGps) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.using_gps_time_sync));
            if (phoneGps) {
                try {
                    manager.requestSingleUpdate(LocationManager.GPS_PROVIDER, this, Looper.getMainLooper());
                    listening = true;
                    main.postDelayed(timeout, 10000);
                } catch (SecurityException | IllegalArgumentException unavailable) {
                    // Permission or provider changed between the check and registration.
                }
            }
            socket = GprmcUdpReceiver.receiveOnce(10100, 3000, new GprmcUdpReceiver.Callback() {
                @Override public void onSuccess(long time, double latitude, double longitude) {
                    int delay = (int) (time - System.currentTimeMillis());
                    main.post(() -> acceptFix(time, delay, latitude, longitude, false));
                }
                @Override public void onFailed(String reason) {
                    main.post(() -> { if (!listening) fallback(); });
                }
            });
        }

        void stopGps() {
            main.removeCallbacks(timeout);
            if (socket != null) socket.close();
            if (listening) manager.removeUpdates(this);
            listening = false;
        }

        @Override public void onLocationChanged(Location location) {
            long time = gpsUtcMillis(location, SystemClock.elapsedRealtimeNanos());
            if (time <= 0) {
                fallback();
                return;
            }
            acceptFix(location.getTime(), (int) (time - System.currentTimeMillis()),
                    location.getLatitude(), location.getLongitude(), true);
        }

        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onProviderDisabled(String provider) { fallback(); }

        void acceptFix(long time, int delay, double lat, double lng, boolean phone) {
            if (active != this || ntp) return;
            close();
            Date date = new Date(time);
            ToastMessage.show((phone ? "GPS UTC Time: " : "GPRMC UTC Time: ") +
                    new SimpleDateFormat("HH:mm:ss").format(date));
            if (phone) rigTime.accept(new SimpleDateFormat("HHmmss").format(date));
            applyOffset(delay);
            if (lat != 0 || lng != 0) {
                String grid = MaidenheadGrid.getGridSquare(new LatLng(lat, lng));
                if (!grid.isEmpty()) saveGrid.accept(grid);
            }
            reportOffset(delay);
            success.run();
        }

        void fallback() {
            if (active != this || ntp) return;
            ntp = true;
            stopGps();
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.using_network_time_sync));
            int before = UtcTimer.total_delay;
            UtcTimer.fetchNetworkOffset(new UtcTimer.AfterSyncTime() {
                @Override public void doAfterSyncTimer(int delay) {
                    main.post(() -> {
                        if (active != Attempt.this) return;
                        active = null;
                        applyOffset(delay);
                        restartTimers.accept(delay - before);
                        reportOffset(delay);
                        rigTime.accept(UtcTimer.getGPSTimeStr());
                        success.run();
                    });
                }
                @Override public void syncFailed(IOException failure) {
                    main.post(() -> {
                        if (active != Attempt.this) return;
                        active = null;
                        ToastMessage.show(failure.getMessage());
                        error.accept(failure.getMessage());
                    });
                }
            });
        }
    }

    private static void applyOffset(int delay) {
        UtcTimer.setTotalDelay(delay);
        int slot = GeneralVariables.isFT4 ? FT8Common.FT4_SLOT_TIME_MILLISECOND
                : FT8Common.FT8_SLOT_TIME_MILLISECOND;
        UtcTimer.ChgsyncTime(delay % slot);
    }

    static long gpsUtcMillis(Location fix, long nowNanos) {
        if (fix == null || fix.getTime() <= 0) return -1;
        return fix.getTime() + (nowNanos - fix.getElapsedRealtimeNanos()) / 1_000_000L;
    }

    private void reportOffset(int offset) {
        if (Math.abs(offset) <= 100) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.config_clock_is_accurate));
            return;
        }
        int message = offset > 0 ? R.string.utc_time_sync_delay_slow : R.string.utc_time_sync_delay_faster;
        ToastMessage.show(String.format(GeneralVariables.getStringFromResource(message), Math.abs(offset)));
        offsetChanged.accept(offset);
    }
}
