package radio.yl3ask.ft8yl.connector;

import android.content.Context;
import android.util.Log;

import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.serialport.util.SerialInputOutputManager;
import java.io.IOException;

/**
 * 有线连接方式的Connector，这里是指USB方式的，继承于BaseRigConnector
 *
 * @author BG7YOZ
 * @date 2023-03-20
 */
public class CableConnector extends BaseRigConnector {
    private static final String TAG = "CableConnector";

    //2023-08-16 由DS1UFX提交修改（基于0.9版），用于(tr)uSDX audio over cat的支持。
    public interface OnCableDataReceived {
        void OnWaveReceived(int bufferLen, float[] buffer);
    }

    private final CableSerialPort cableSerialPort;

    private final BaseRig cableConnectedRig;
    private OnCableDataReceived onCableDataReceived;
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
        //只处理RTS和DTR
        switch (getControlMode()) {
            case ControlMode.DTR:
                cableSerialPort.setDTR_On(on);//打开和关闭DTR
                break;
            case ControlMode.RTS:
                cableSerialPort.setRTS_On(on);//打开和关闭RTS
                break;
        }
    }

    @Override
    public void setPttOn(byte[] command) {
        cableSerialPort.sendData(command);//以CAT指令发送PTT
    }


    //以下是（tr）uSDX与wave有关的代码，是2023-08-16 由DS1UFX提交修改（基于0.9版），用于(tr)uSDX audio over cat的支持。
    @Override
    public void sendWaveData(byte[] data) {
        sendData(data);
    }

//    @Override
//    public void sendWaveData(float[] data) {
//        // TODO float to byte
//        byte[] wave = new byte[data.length * 4];
//
//        sendWaveData(wave);
//    }

    @Override
    public void receiveWaveData(float[] data) {
        Log.i(TAG, "received wave data");

        if (onCableDataReceived != null) {
            Log.i(TAG, "call onCableDataReceived.OnWaveReceived");
            onCableDataReceived.OnWaveReceived(data.length, data);
        }
    }

    public void setOnCableDataReceived(OnCableDataReceived onCableDataReceived) {
        this.onCableDataReceived = onCableDataReceived;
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
		
		 // 先確保 serialPort 已經釋放
		if (cableSerialPort != null) {
			try {
				cableSerialPort.disconnect();  // 照你原本的架構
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
