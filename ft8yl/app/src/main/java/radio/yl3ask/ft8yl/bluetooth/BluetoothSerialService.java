package radio.yl3ask.ft8yl.bluetooth;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.Nullable;

import java.io.IOException;

/**
 * Bluetooth serial port service.
 * BG7YOZ
 * 2023-03
 */
public class BluetoothSerialService extends Service {

    public class SerialBinder extends Binder {
        public BluetoothSerialService getService() { return BluetoothSerialService.this; }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final IBinder binder = new SerialBinder();
    private volatile BluetoothSerialSocket socket;

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    @Nullable
    @Override public IBinder onBind(Intent intent) {
        return binder;
    }

    /** Each binding supplies its own listener. Never forward a queued event to a later binding. */
    public synchronized void connect(BluetoothSerialSocket source, BluetoothSerialListener owner) throws IOException {
        disconnect();
        socket = source;
        source.connect(new BluetoothSerialListener() {
            private void deliver(Runnable event) {
                main.post(() -> {
                    if (socket == source) event.run();
                });
            }

            @Override public void onSerialConnect() { deliver(owner::onSerialConnect); }
            @Override public void onSerialConnectError(Exception e) { deliver(() -> owner.onSerialConnectError(e)); }
            @Override public void onSerialRead(byte[] data) { deliver(() -> owner.onSerialRead(data)); }
            @Override public void onSerialIoError(Exception e) { deliver(() -> owner.onSerialIoError(e)); }
        });
    }

    public synchronized void disconnect() {
        BluetoothSerialSocket old = socket;
        socket = null;
        if (old != null) old.disconnect();
    }

    public void write(byte[] data) throws IOException {
        BluetoothSerialSocket current = socket;
        if (current == null) throw new IOException("not connected");
        current.write(data);
    }
}
