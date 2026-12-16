package radio.yl3ask.ft8yl.connector;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialListener;
import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialService;
import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialSocket;

import java.io.IOException;

/**
 * Radio control connection over Bluetooth serial.
 *
 * @author BG7YOZ
 */
public class BluetoothRigConnector extends BaseRigConnector implements ServiceConnection, BluetoothSerialListener {
    private enum Connected {False, Pending, True}

    private static final String TAG = "BluetoothRigConnector";
    private volatile BluetoothSerialService service;
    private volatile Connected connected = Connected.False;
    private final String deviceAddress;
    private final Context context;
    private boolean bound;
    private volatile boolean closed;

    public BluetoothRigConnector(Context context, String address, int controlMode) {
        super(controlMode);
        deviceAddress = address;
        this.context = context.getApplicationContext();
    }

    @Override public synchronized void connect() {
        if (closed || bound) return;
        Intent intent = new Intent(context, BluetoothSerialService.class);
        try {
            bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
        } catch (SecurityException denied) {
            getOnConnectorStateChanged().onRunError(denied.getMessage());
            return;
        }
        if (!bound) getOnConnectorStateChanged().onRunError("Cannot bind Bluetooth serial service");
    }

    @Override public synchronized void onServiceConnected(ComponentName componentName, IBinder iBinder) {
        if (closed || !bound) return;
        service = ((BluetoothSerialService.SerialBinder) iBinder).getService();
        socketConnect();
    }

    @Override
    public synchronized void onServiceDisconnected(ComponentName componentName) {
        if (closed) return;
        socketDisconnect();
        service = null;
    }

    @Override
    public void onSerialConnect() {
        if (closed) return;
        Log.d(TAG, "onSerialConnect: connected");
        connected = Connected.True;
        getOnConnectorStateChanged().onConnected();
    }

    @Override
    public void onSerialConnectError(Exception e) {
        if (closed) return;
        Log.e(TAG, "onSerialConnectError: " + e.getMessage());
        getOnConnectorStateChanged().onRunError(e.getMessage());
        socketDisconnect();
    }


    @Override
    public void onSerialRead(byte[] data) {
        if (closed) return;
        if (data.length > 0) {
            //Log.d(TAG, "onSerialRead: " + BaseRig.byteToStr(data));
            radio.yl3ask.ft8yl.rigs.OnConnectReceiveData receiver = getOnConnectReceiveData();
            if (receiver != null){
                receiver.onData(data);
            }
        }
    }

    @Override
    public void onSerialIoError(Exception e) {
        if (closed) return;
        Log.e(TAG, "onSerialIoError: " + e.getMessage());
        getOnConnectorStateChanged().onRunError(e.getMessage());
        socketDisconnect();
    }

    private synchronized void socketDisconnect() {
        connected = Connected.False;
        if (service != null) service.disconnect();
        getOnConnectorStateChanged().onDisconnected();
    }

    /*
     * Serial + UI
     */
    private synchronized void socketConnect() {
        if (closed || service == null || connected == Connected.Pending) return;
        try {
            BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(deviceAddress);
            Log.d(TAG, "connecting..."+connected);
            connected = Connected.Pending;
            BluetoothSerialSocket socket = new BluetoothSerialSocket(context, device);
            service.connect(socket, this);
        } catch (Exception e) {
            onSerialConnectError(e);
        }
    }

    public void sendCommand(byte[] data) {
        if (connected != Connected.True) {
            Log.e(TAG, "sendCommand: Bluetooth not connected");
            socketConnect();
            return;
        }

        try {
            writeCat(data);
        } catch (IOException e) {
            getOnConnectorStateChanged().onRunError(e.getMessage());
        }
    }

    @Override
    public synchronized void sendData(byte[] data) {
        super.sendData(data);
        sendCommand(data);
    }

    @Override
    public synchronized void writeCat(byte[] data) throws IOException {
        BluetoothSerialService current = service;
        if (connected != Connected.True || current == null) throw new IOException("Bluetooth CAT disconnected");
        current.write(data);
    }

    @Override public synchronized void disconnect() {
        if (closed) return;
        closed = true;
        try {
            socketDisconnect();
        } finally {
            service = null;
            if (bound) context.unbindService(this);
            bound = false;
        }
    }
}
