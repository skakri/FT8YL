package radio.yl3ask.ft8yl.bluetooth;
/**
 * Bluetooth serial port socket.
 * BG7YOZ
 * 2023-03
 */

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import java.io.IOException;
import java.security.InvalidParameterException;
import java.util.Arrays;
import java.util.UUID;

public class BluetoothSerialSocket implements Runnable {

    private static final UUID BLUETOOTH_SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private final BroadcastReceiver disconnectBroadcastReceiver;

    private final Context context;
    private volatile BluetoothSerialListener listener;
    private final BluetoothDevice device;
    private volatile BluetoothSocket socket;
    private volatile boolean connected;

    public BluetoothSerialSocket(Context context, BluetoothDevice device) {
        if(context instanceof Activity)
            throw new InvalidParameterException("expected non UI context");
        this.context = context;
        this.device = device;
        disconnectBroadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                BluetoothSerialListener current = listener;
                if (current != null) current.onSerialIoError(new IOException("background disconnect"));
                disconnect(); // disconnect now, else would be queued until UI re-attached
            }
        };
    }

    @SuppressLint("MissingPermission")
    String getName() {
        return device.getName() != null ? device.getName() : device.getAddress();
    }

    /**
     * connect-success and most connect-errors are returned asynchronously to listener
     */
    void connect(BluetoothSerialListener listener) throws IOException {
        this.listener = listener;
        IntentFilter filter = new IntentFilter(BluetoothConstants.INTENT_ACTION_DISCONNECT);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(disconnectBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(disconnectBroadcastReceiver, filter);
        }
        new Thread(this, "bluetooth-serial").start();
    }

    synchronized void disconnect() {
        listener = null;
        connected = false;
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) { }
            socket = null;
        }
        try { context.unregisterReceiver(disconnectBroadcastReceiver); }
        catch (IllegalArgumentException ignored) { }
    }

    void write(byte[] data) throws IOException {
        BluetoothSocket current = socket;
        if (!connected || current == null) throw new IOException("not connected");
        current.getOutputStream().write(data);
    }

    @SuppressLint("MissingPermission")
    @Override public void run() {
        BluetoothSerialListener owner = listener;
        if (owner == null) return;
        try (BluetoothSocket link = device.createRfcommSocketToServiceRecord(BLUETOOTH_SPP)) {
            // Publish before blocking in connect so disconnect can always close the right socket.
            synchronized (this) {
                if (listener != owner) return;
                socket = link;
            }
            link.connect();
            synchronized (this) {
                if (listener != owner) return;
                connected = true;
            }
            owner.onSerialConnect();
            byte[] buffer = new byte[1024];
            while (listener == owner) {
                int count = link.getInputStream().read(buffer);
                if (count < 0) throw new IOException("Bluetooth serial stream closed");
                owner.onSerialRead(Arrays.copyOf(buffer, count));
            }
        } catch (Exception error) {
            if (listener == owner) {
                if (connected) owner.onSerialIoError(error);
                else owner.onSerialConnectError(error);
            }
        } finally {
            connected = false;
        }
    }
}
