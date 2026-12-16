package radio.yl3ask.ft8yl.bluetooth;
/**
 * Bluetooth state broadcast receiver: connect, disconnect, state change.
 * @writer bg7yoz
 * @date 2022-07-22
 */

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.ui.ToastMessage;

public class BluetoothStateBroadcastReceive extends BroadcastReceiver {
    private final MainViewModel mainViewModel;

    public BluetoothStateBroadcastReceive(MainViewModel mainViewModel) {
        this.mainViewModel = mainViewModel;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED:
                if (!BluetoothAccess.headsetConnected(context)) mainViewModel.setBlueToothOff();
                break;

            case BluetoothDevice.ACTION_ACL_CONNECTED:
            case BluetoothDevice.ACTION_ACL_DISCONNECTED:
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device == null) return;
                try {
                    BluetoothAccess.requireAdapter(context);
                    int label = BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)
                            ? R.string.bluetooth_is_connected : R.string.bluetooth_is_diconnected;
                    ToastMessage.show(String.format(GeneralVariables.getStringFromResource(label), device.getName()));
                } catch (SecurityException | IllegalStateException unavailable) {
                    // A queued broadcast can outlive permission to read the device name.
                }
                break;

            case AudioManager.ACTION_AUDIO_BECOMING_NOISY:
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.sound_source_switched));
                break;


            case BluetoothAdapter.ACTION_STATE_CHANGED:
                int blueState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0);
                switch (blueState) {
                    case BluetoothAdapter.STATE_OFF:
                        ToastMessage.show(GeneralVariables.getStringFromResource(R.string.bluetooth_turn_off));
                        break;
                    case BluetoothAdapter.STATE_ON:
                        ToastMessage.show(GeneralVariables.getStringFromResource(R.string.bluetooth_turn_on));
                        break;
                }
                break;

        }
    }

}
