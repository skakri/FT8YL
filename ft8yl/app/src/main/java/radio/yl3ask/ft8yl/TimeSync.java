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

    /** {@code asked}: the operator pressed the button, so every outcome is reported. */
    void start(Context context, Activity activity, boolean asked) {
        close();
        boolean allowed = ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!allowed) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        }
        LocationManager manager = context.getApplicationContext().getSystemService(LocationManager.class);
        active = new Attempt(manager, asked);
        active.start(allowed && manager != null && manager.isProviderEnabled(LocationManager.GPS_PROVIDER));
    }

    @Override public void close() {
        Attempt previous = active;
        active = null;
        if (previous != null) previous.stopGps();
    }

    private final class Attempt implements LocationListener {
        private final LocationManager manager;
        private final boolean asked;
        private final Runnable timeout = this::fallback;
        private boolean listening, ntp;
        private DatagramSocket socket;

        Attempt(LocationManager manager, boolean asked) {
            this.manager = manager;
            this.asked = asked;
        }

        void start(boolean phoneGps) {
            if (asked) ToastMessage.show(GeneralVariables.getStringFromResource(R.string.time_sync_started));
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
            if (phone) rigTime.accept(new SimpleDateFormat("HHmmss").format(new Date(time)));
            applyOffset(delay);
            if (lat != 0 || lng != 0) {
                String grid = MaidenheadGrid.getGridSquare(new LatLng(lat, lng));
                if (!grid.isEmpty()) saveGrid.accept(grid);
            }
            finished(phone ? Source.GPS : Source.GPRMC, delay);
        }

        void fallback() {
            if (active != this || ntp) return;
            ntp = true;
            stopGps();
            int before = UtcTimer.total_delay;
            UtcTimer.fetchNetworkOffset(new UtcTimer.AfterSyncTime() {
                @Override public void doAfterSyncTimer(int delay) {
                    main.post(() -> {
                        if (active != Attempt.this) return;
                        active = null;
                        applyOffset(delay);
                        restartTimers.accept(delay - before);
                        rigTime.accept(UtcTimer.getGPSTimeStr());
                        finished(Source.NETWORK, delay);
                    });
                }
                @Override public void syncFailed(IOException failure) {
                    main.post(() -> {
                        if (active != Attempt.this) return;
                        active = null;
                        LogExt.e("TimeSync", "No network time: " + failure.getMessage());
                        finished(Source.NONE, 0);
                    });
                }
            });
        }

        private void finished(Source source, int offset) {
            LogExt.i("TimeSync", source + ", offset " + offset + " ms");
            ToastMessage.show(notice(source, offset, asked), asked);
            if (Math.abs(offset) > 100) offsetChanged.accept(offset);
        }
    }

    enum Source { GPS, GPRMC, NETWORK, NONE }

    /** What to tell the operator, or null when a check nobody asked for went as it should. */
    static String notice(Source source, int offset, boolean asked) {
        if (source == Source.NONE) return GeneralVariables.getStringFromResource(R.string.time_sync_none);
        if (!asked) return source == Source.NETWORK
                ? GeneralVariables.getStringFromResource(R.string.time_sync_no_gps) : null;
        String from = source == Source.NETWORK
                ? GeneralVariables.getStringFromResource(R.string.time_sync_network) : source.name();
        return String.format(GeneralVariables.getStringFromResource(R.string.time_sync_done), from, offset);
    }

    private static void applyOffset(int delay) {
        UtcTimer.setTotalDelay(delay);
    }

    static long gpsUtcMillis(Location fix, long nowNanos) {
        if (fix == null || fix.getTime() <= 0) return -1;
        return fix.getTime() + (nowNanos - fix.getElapsedRealtimeNanos()) / 1_000_000L;
    }
}
