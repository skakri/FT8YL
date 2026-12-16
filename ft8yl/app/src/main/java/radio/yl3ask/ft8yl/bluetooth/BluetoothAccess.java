package radio.yl3ask.ft8yl.bluetooth;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** Check each operation, since permission can change while the picker or service is open. */
public final class BluetoothAccess {
    private BluetoothAccess() {}

    public static BluetoothAdapter requireAdapter(Context context) {
        String permission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? Manifest.permission.BLUETOOTH_CONNECT : Manifest.permission.BLUETOOTH;
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("Bluetooth permission is required.");
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) throw new IllegalStateException("Bluetooth is unavailable on this device.");
        return adapter;
    }

    @SuppressLint("MissingPermission")
    public static boolean headsetConnected(Context context) {
        try {
            BluetoothAdapter adapter = requireAdapter(context);
            return adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
                    || adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED;
        } catch (SecurityException | IllegalStateException unavailable) {
            return false;
        }
    }
}
