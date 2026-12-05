package radio.yl3ask.ft8yl.connector;
/**
 * 用于连接电台的基础类，蓝牙、USB线、FLEX网络、ICOM网络都是继承于此
 *
 * @author BG7YOZ
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.rigs.OnConnectReceiveData;
import radio.yl3ask.ft8yl.rigs.OnRigStateChanged;
import java.io.IOException;


public class BaseRigConnector {
    /** Write CAT bytes with explicit failure reporting for a Hamlib session. */
    public void writeCat(byte[] data) throws IOException {
        throw new IOException("This connection does not support a reliable CAT byte stream");
    }
    private volatile boolean connected;//是否处于连接状态
    private volatile OnConnectReceiveData onConnectReceiveData;//当接收到数据后的动作
    private OnConnectReceiveData exclusiveCatReceiver;
    private volatile CatTransportLost exclusiveCatLoss;
    public interface CatTransportLost { void onLost(IOException error); }
    private int controlMode;//控制模式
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
     * 发送数据
     * @param data 数据
     */
    //public synchronized void sendData(byte[] data){};
	public synchronized void sendData(byte[] data){
		// 1️⃣ 先印到 SSE（標示為 TX）
		radio.yl3ask.ft8yl.rigs.BaseRig.SendtoSSE("➡️ TX [" 
			+ radio.yl3ask.ft8yl.rigs.BaseRig.bytesToHex(data) + "]"+data);

		// 2️⃣ 再呼叫真正送出的方法（由子類別實作）
		onSendData(data);
	}
	
	// 這是子類別的實際送出方法（USB、Bluetooth、Network）
	protected void onSendData(byte[] data){
		// 由 CableConnector / BluetoothConnector / NetworkConnector 覆寫
	}
	
	
	

    /**
     * 设置PTT状态，ON OFF,如果是RTS和DTR，这个是在有线方式才有的，在CableConnector中会重载此方法
     * @param on 是否ON
     */
    public void setPttOn(boolean on){};

    /**
     * 使用发送数据的方式设置PTT状态
     * @param command 指令数据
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


    /**
     * 2023-08-16 由DS1UFX提交修改（基于0.9版），用于(tr)uSDX audio over cat的支持。
     * 发送音频数据流，把16位int格式转为32位float格式
     * @param data byte格式，实际上是16位的int
     */
    public void sendWaveData(byte[] data){
        float[] waveFloat=new float[data.length/2];
        for (int i = 0; i <waveFloat.length ; i++) {
            waveFloat[i]=readShortBigEndianData(data,i*2)/32768.0f;
        }
        sendWaveData(waveFloat);
    }

    public void sendWaveData(float[] data){
        //留给网络方式发送音频流
    }
    public void sendFt8A91(byte[] a91,float baseFreq){
        //用于给x6100的ft8cns模式
    }

    public void setRFVolume(int volume){
        //用于给x6100的ft8cns模式
    }

    //2023-08-16 由DS1UFX提交修改（基于0.9版），用于(tr)uSDX audio over cat的支持。
    public void receiveWaveData(byte[] data){
        float[] waveFloat=new float[data.length/2];
        for (int i = 0; i <waveFloat.length ; i++) {
            waveFloat[i]=readShortBigEndianData(data,i*2)/32768.0f;
        }
        receiveWaveData(waveFloat);
    }
    public void receiveWaveData(short[] data){
        float[] waveFloat=new float[data.length];
        for (int i = 0; i <waveFloat.length ; i++) {
            waveFloat[i]=data[i]/32768.0f;
        }
        receiveWaveData(waveFloat);
    }
    public void receiveWaveData(float[] data){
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
     * 从流数据中读取小端模式的Short
     *
     * @param data  流数据
     * @param start 起始点
     * @return Int16
     */
    public static short readShortBigEndianData(byte[] data, int start) {
        if (data.length - start < 2) return 0;
        return (short) ((short) data[start] & 0xff
                | ((short) data[start + 1] & 0xff) << 8);
    }
}
