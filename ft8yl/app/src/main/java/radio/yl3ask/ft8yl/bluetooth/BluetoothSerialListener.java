package radio.yl3ask.ft8yl.bluetooth;

/**
 * Callback interface for the Bluetooth serial port.
 * BG7YOZ
 * 2023-03
 */
public interface BluetoothSerialListener {
    void onSerialConnect      ();
    void onSerialConnectError (Exception e);
    void onSerialRead         (byte[] data);
    void onSerialIoError      (Exception e);
}
