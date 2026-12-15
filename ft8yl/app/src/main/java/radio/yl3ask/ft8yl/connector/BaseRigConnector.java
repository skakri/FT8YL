package radio.yl3ask.ft8yl.connector;

import radio.yl3ask.ft8yl.rigs.OnConnectReceiveData;
import radio.yl3ask.ft8yl.rigs.OnRigStateChanged;
import java.io.IOException;


/**
 * Base connection for radio control transports.
 *
 * @author BG7YOZ
 */
public class BaseRigConnector {
    /** Write CAT bytes with explicit failure reporting for a Hamlib session. */
    public void writeCat(byte[] data) throws IOException {
        throw new IOException("This connection does not support a reliable CAT byte stream");
    }
    private volatile boolean connected;//Whether connected
    private volatile OnConnectReceiveData onConnectReceiveData;//Action when data is received
    private OnConnectReceiveData exclusiveCatReceiver;
    private volatile CatTransportLost exclusiveCatLoss;
    public interface CatTransportLost { void onLost(IOException error); }
    private int controlMode;//Control mode
    private OnRigStateChanged onRigStateChanged;
    private final OnConnectorStateChanged onConnectorStateChanged=new OnConnectorStateChanged() {
        @Override
        public void onDisconnected() {
            connected=false;
            CatTransportLost loss = exclusiveCatLoss;
            if (loss != null) loss.onLost(new IOException("CAT transport disconnected"));
            if (onRigStateChanged!=null){
                onRigStateChanged.onDisconnected();
            }
        }

        @Override
        public void onConnected() {
            connected=true;
            if (onRigStateChanged!=null){
                onRigStateChanged.onConnected();
            }
        }

        @Override
        public void onRunError(String message) {
            connected=false;
            CatTransportLost loss = exclusiveCatLoss;
            if (loss != null) loss.onLost(new IOException("CAT transport error: " + message));
            if (onRigStateChanged!=null){
                onRigStateChanged.onRunError(message);
            }
        }
    };
    public BaseRigConnector(int controlMode) {
        this.controlMode=controlMode;
    }

    /**
     * Send data
     * @param data data
     */
    //public synchronized void sendData(byte[] data){};
	public synchronized void sendData(byte[] data){
		// 1️⃣ First log to SSE (marked as TX)
		radio.yl3ask.ft8yl.rigs.BaseRig.SendtoSSE("➡️ TX [" 
			+ radio.yl3ask.ft8yl.rigs.BaseRig.bytesToHex(data) + "]"+data);

		// 2️⃣ Then call the actual send method (implemented by subclasses)
		onSendData(data);
	}
	
	// Actual send method for subclasses (USB, Bluetooth, Network)
	protected void onSendData(byte[] data){
		// Overridden by CableConnector / BluetoothConnector / NetworkConnector
	}
	
	
	

    /**
     * Set PTT state ON/OFF. RTS and DTR exist only for wired connections; CableConnector overrides this
     * @param on whether ON
     */
    public void setPttOn(boolean on){};

    /**
     * Set PTT state by sending data
     * @param command command data
     */
    public void setPttOn(byte[] command){};

    public void setControlMode(int mode){
        controlMode=mode;
    }

    public int getControlMode() {
        return controlMode;
    }

    public synchronized void setOnConnectReceiveData(OnConnectReceiveData receiveData){
        if (exclusiveCatReceiver != null && receiveData != exclusiveCatReceiver)
            throw new IllegalStateException("CAT receive stream is exclusively owned");
        onConnectReceiveData=receiveData;
    }

    /** Claim the byte stream only after the previous CAT reader has detached. */
    public synchronized void claimCatReceiver(OnConnectReceiveData receiver, CatTransportLost loss) throws IOException {
        if (receiver == null) throw new IllegalArgumentException("receiver");
        if (loss == null) throw new IllegalArgumentException("loss");
        if (onConnectReceiveData != null || exclusiveCatReceiver != null)
            throw new IOException("CAT receive stream already has an owner");
        if (!isConnected()) throw new IOException("CAT transport is not connected");
        exclusiveCatReceiver = receiver;
        exclusiveCatLoss = loss;
        onConnectReceiveData = receiver;
    }

    /** A stale session cannot detach a newer receiver. */
    public synchronized void releaseCatReceiver(OnConnectReceiveData receiver) {
        if (exclusiveCatReceiver == receiver && receiver != null) {
            onConnectReceiveData = null;
            exclusiveCatLoss = null;
            exclusiveCatReceiver = null;
        }
    }


    public void sendWaveData(float[] data, AudioDelivery delivery){
        //Reserved for network connectors to send the audio stream
    }
    public void sendFt8A91(byte[] a91,float baseFreq){
        //Used for the X6100 ft8cns mode
    }

    public void setRFVolume(int volume){
        //Used for the X6100 ft8cns mode
    }

    public OnConnectReceiveData getOnConnectReceiveData() {
        return onConnectReceiveData;
    }
    public void connect(){
    }
    public void disconnect(){
    }

    public OnRigStateChanged getOnRigStateChanged() {
        return onRigStateChanged;
    }

    public void setOnRigStateChanged(OnRigStateChanged onRigStateChanged) {
        this.onRigStateChanged = onRigStateChanged;
    }

    public OnConnectorStateChanged getOnConnectorStateChanged() {
        return onConnectorStateChanged;
    }
    public boolean isConnected(){
        return connected;
    }

    /**
     * Read a little-endian Short from stream data
     *
     * @param data  stream data
     * @param start start offset
     * @return Int16
     */
    public static short readShortBigEndianData(byte[] data, int start) {
        if (data.length - start < 2) return 0;
        return (short) ((short) data[start] & 0xff
                | ((short) data[start + 1] & 0xff) << 8);
    }
}
