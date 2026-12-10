package radio.yl3ask.ft8yl.connector;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialListener;
import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialService;
import radio.yl3ask.ft8yl.bluetooth.BluetoothSerialSocket;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.io.IOException;

/**
 * Radio control connection over Bluetooth serial.
 *
 * @author BG7YOZ
 */
public class BluetoothRigConnector extends BaseRigConnector implements ServiceConnection, BluetoothSerialListener {
    private enum Connected {False, Pending, True}
    private static BluetoothRigConnector connector=null;

    public static BluetoothRigConnector getInstance(Context context, String address, int controlMode){
        if (connector!=null){
            if (!connector.getDeviceAddress().equals(address)) {
                if (connector.connected== Connected.True) {
                    connector.socketDisconnect();
                }
                connector.setDeviceAddress(address);
                connector.socketConnect();
            }

            return connector;
        }else {
            return new BluetoothRigConnector(context,address,controlMode);
        }
    }

    private static final String TAG = "BluetoothRigConnector";
    //private static ServiceConnection connection;
    private boolean initialStart = true;
    private volatile BluetoothSerialService service = null;
    private volatile Connected connected = Connected.False;
    private String deviceAddress;
    private Context context;


    public BluetoothRigConnector(Context context, String address, int controlMode) {
        super(controlMode);
        connector=this;
        deviceAddress = address;
        this.context = context;

        context.stopService(new Intent(context, BluetoothSerialService.class));
        context.bindService(new Intent(context, BluetoothSerialService.class), this, Context.BIND_AUTO_CREATE);

    }

    public String getDeviceAddress() {
        return deviceAddress;
    }

    public void setDeviceAddress(String deviceAddress) {
        this.deviceAddress = deviceAddress;
    }

    @Override
    public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
        service = ((BluetoothSerialService.SerialBinder) iBinder).getService();
        service.attach(this);
        if (initialStart) {
            initialStart = false;
            //getActivity().runOnUiThread(this::connect);
            socketConnect();
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName componentName) {
        socketDisconnect();
        service = null;
    }

    @Override
    public void onSerialConnect() {
        Log.d(TAG, "onSerialConnect: connected");
        connected = Connected.True;
        getOnConnectorStateChanged().onConnected();
    }

    @Override
    public void onSerialConnectError(Exception e) {
        Log.e(TAG, "onSerialConnectError: " + e.getMessage());
        getOnConnectorStateChanged().onRunError(e.getMessage());
        socketDisconnect();
    }


    @Override
    public void onSerialRead(byte[] data) {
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
        Log.e(TAG, "onSerialIoError: " + e.getMessage());
        getOnConnectorStateChanged().onRunError(e.getMessage());
        socketDisconnect();
    }

    public void socketDisconnect() {
        connected = Connected.False;
        getOnConnectorStateChanged().onDisconnected();
		if(service!=null)
			service.disconnect();
		else
			Log.e(TAG,"!!!!---- Sock is null"); //BV6LC
    }

    /*
     * Serial + UI
     */
    public void socketConnect() {
        try {
			if(connector.connected==Connected.False){
				ToastMessage.show(String.format(
						GeneralVariables.getStringFromResource(R.string.connect_bluetooth_spp) //Connecting to Bluetooth serial port
						,deviceAddress));
			}
            BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(deviceAddress);
            Log.d(TAG, "connecting..."+connector.connected);
            connected = Connected.Pending;
            BluetoothSerialSocket socket = new BluetoothSerialSocket(context, device);
            service.connect(socket);
        } catch (Exception e) {
            onSerialConnectError(e);
        }
    }

    public void sendCommand(byte[] data) {
        //Log.d(TAG, "sendCommand: "+BaseRig.byteToStr(data) );
        if (connected != Connected.True) {
            Log.e(TAG, "sendCommand: Bluetooth not connected");
            socketConnect();
            return;
        }

        try {
            service.write(data);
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
        try {
            current.write(data);
        } catch (NullPointerException disconnected) {
            // Service teardown may clear its socket after the connected check.
            throw new IOException("Bluetooth CAT disconnected during write", disconnected);
        }
    }

    @Override
    public void setPttOn(byte[] command) {
        sendData(command);//Send PTT as a CAT command
    }

    @Override
    public void connect() {
        super.connect();
        socketConnect();
    }
    @Override
    public void disconnect() {
        super.disconnect();
        socketDisconnect();
    }
}
