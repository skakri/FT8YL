package radio.yl3ask.ft8yl.connector;

import android.content.Context;
import android.util.Log;

import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.serialport.util.SerialInputOutputManager;
import java.io.IOException;

/**
 * Wired (USB) connector, extends BaseRigConnector
 *
 * @author BG7YOZ
 * @date 2023-03-20
 */
public class CableConnector extends BaseRigConnector {
    private static final String TAG = "CableConnector";

    private final CableSerialPort cableSerialPort;

    private final BaseRig cableConnectedRig;
    private HardwarePttLine hardwarePtt;

    public CableConnector(Context context, CableSerialPort.SerialPort serialPort, int baudRate
                          //, int controlMode) {
            , int controlMode, BaseRig cableConnectedRig) {
        super(controlMode);
        this.cableConnectedRig = cableConnectedRig;
        cableSerialPort = new CableSerialPort(context, serialPort, baudRate, getOnConnectorStateChanged());
        cableSerialPort.ioListener = new SerialInputOutputManager.Listener() {
            @Override
            public void onNewData(byte[] data) {
                radio.yl3ask.ft8yl.rigs.OnConnectReceiveData receiver = getOnConnectReceiveData();
                if (receiver != null) {
                    receiver.onData(data);
                }
            }

            @Override
            public void onRunError(Exception e) {
                Log.e(TAG, "CableConnector error: " + e.getMessage());
                try { releaseHardwarePtt(); }
                catch (IOException releaseError) { e.addSuppressed(releaseError); }
                getOnConnectorStateChanged().onRunError("Serial port disconnected: " + e);
            }
        };
        //connect();
    }

    @Override
    public synchronized void sendData(byte[] data) {
        cableSerialPort.sendData(data);
    }

    @Override
    public synchronized void writeCat(byte[] data) throws IOException {
        try {
            if (!cableSerialPort.sendData(data)) throw new IOException("USB CAT write failed or device disconnected");
        } catch (NullPointerException disconnected) {
            // The serial I/O callback can close the device concurrently with a write.
            throw new IOException("USB CAT disconnected during write", disconnected);
        }
    }

    /** Claim RTS/DTR exclusively; CAT PTT is managed by Hamlib separately. */
    public synchronized HardwarePttLine acquireHardwarePtt() throws IOException {
        if (hardwarePtt != null && !hardwarePtt.isClosed())
            throw new IOException("USB PTT line already has an owner");
        int mode = getControlMode();
        if (mode != ControlMode.RTS && mode != ControlMode.DTR)
            throw new IOException("USB PTT requires RTS or DTR mode");
        hardwarePtt = new HardwarePttLine(asserted -> cableSerialPort.writePttLine(mode, asserted));
        return hardwarePtt;
    }

    private synchronized void releaseHardwarePtt() throws IOException {
        if (hardwarePtt == null) return;
        HardwarePttLine owned = hardwarePtt;
        hardwarePtt = null;
        owned.close();
    }


    @Override
    public synchronized void setPttOn(boolean on) {
        if (hardwarePtt != null && !hardwarePtt.isClosed())
            throw new IllegalStateException("USB PTT line is exclusively owned");
        //Only handles RTS and DTR
        switch (getControlMode()) {
            case ControlMode.DTR:
                cableSerialPort.setDTR_On(on);//Set DTR on/off
                break;
            case ControlMode.RTS:
                cableSerialPort.setRTS_On(on);//Set RTS on/off
                break;
        }
    }

    @Override
    public void setPttOn(byte[] command) {
        cableSerialPort.sendData(command);//Send PTT as a CAT command
    }


    @Override
    public void connect() {
        super.connect();
        cableSerialPort.connect();
    }

    @Override
    public void disconnect() {
        try { releaseHardwarePtt(); }
        catch (IOException error) {
            Log.e(TAG, "Could not release USB PTT: " + error.getMessage());
            getOnConnectorStateChanged().onRunError("Could not release USB PTT: " + error.getMessage());
        }
        cableConnectedRig.onDisconnecting();
        //super.disconnect();
        //cableSerialPort.disconnect();
		
		 // First make sure serialPort has been released
		if (cableSerialPort != null) {
			try {
				cableSerialPort.disconnect();  // Following the existing architecture
			} catch (Exception e) {
				Log.e("CableConnector", "Error during cableSerialPort.disconnect(): " + e.getMessage());
			}
		}

		try {
			super.disconnect();
		} catch (Exception e) {
			Log.e("CableConnector", "Error during super.disconnect(): " + e.getMessage());
		}
		
    }
}
