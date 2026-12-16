package radio.yl3ask.ft8yl.rigs;

import java.io.IOException;
import radio.yl3ask.ft8yl.RadioPanelController;
import radio.yl3ask.ft8yl.hamlib.HamlibRig;
import radio.yl3ask.ft8yl.radio.RadioController;
import radio.yl3ask.ft8yl.connector.AudioDelivery;
import androidx.lifecycle.MutableLiveData;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;

import radio.yl3ask.ft8yl.GeneralVariables;

import android.util.Log;
import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.R;


/**
 * Abstract radio class.
 * @author BGY70Z
 * @date 2023-03-20
 */
public abstract class BaseRig implements RadioPanelController.Link {
    /** Native network rigs have no CAT backend. A disconnected CAT route throws instead. */
    @Override public HamlibRig hamlib() throws IOException { return null; }
    public boolean usesHamlib() { return false; }
    public DigibrigLink digibrig() { return null; }
    public RadioController.Plan prepareForTransmit(long receiveHz, float audioHz) throws IOException {
        return null;
    }

    public boolean tuneNetworkReceive(long hz) { return false; }

	static final String  TAG = "BaseRig";
    private volatile long freq;//Current frequency
    public MutableLiveData<Long> mutableFrequency = new MutableLiveData<>();
    private int controlMode;//Control mode
    private volatile OnRigStateChanged onRigStateChanged;//Callback when radio state changes
    private int civAddress;//CI-V address
    private int baudRate;//Baud rate
    private volatile boolean isPttOn; // Also read by the meter worker.
    private volatile BaseRigConnector connector = null;//Radio connection object
	

    public abstract boolean isConnected();//Whether the radio is connected

    /** Network rigs put the radio in data USB when the band changes; Hamlib rigs set modes through CAT. */
    public void setUsbModeToRig() { }

	
	
	public static String bytesToHex(byte[] bytes) {
    StringBuilder sb = new StringBuilder();
		for (byte b : bytes) {
			sb.append(String.format("%02X", b)); // Uppercase: 0A1F; use %02x for lowercase: 0a1f
		}
		return sb.toString();
	}
	
	
	
	

	public static void SendtoSSE(String msg) { // Send Command
	    String fntcolor="black";
		
		if (msg.contains("➡️")) {
			fntcolor = "blue";
		} else if ( msg.contains("⬅️") || msg.contains("ℹ")) {
			fntcolor = "green";
		}	
		  else if ( msg.contains("⚠") ) {
			fntcolor = "red";  
		}
		
        GeneralVariables.sendToSSE(TAG , "D", "<font color=\""+fntcolor+"\">"+msg+"</font>");
    }
	public static void SendtoSSE(byte[] cmdBytes) { // Send Command
		try {
			String msg = new String(cmdBytes, "UTF-8");  // or use StandardCharsets.UTF_8
			BaseRig.SendtoSSE("HEX:["+bytesToHex(cmdBytes) + "] " + msg);
		} catch (Exception e) {
			Log.e("SendCommand", "Cannot convert byte[] to string: " + e.getMessage());
		}
    }
	
	public static void SendtoSSE(String msg,byte[] cmdBytes) { // Send Command
		try {
			String msg1 = new String(cmdBytes, "UTF-8");  // or use StandardCharsets.UTF_8
			BaseRig.SendtoSSE(msg + "Hex:["+bytesToHex(cmdBytes) + "] ["+ msg1+"]");
		} catch (Exception e) {
			Log.e("SendCommand", "Cannot convert byte[] to string: " + e.getMessage());
		}
    }
	
	public static void SendtoSSE(String msg1,String msg2) { // Send Command
		SendtoSSE(msg1 + msg2);
    }
	
	

    public abstract void onReceiveData(byte[] data);//Action when the radio sends data back

    public abstract void readFreqFromRig();//Read the frequency from the radio

    public abstract String getName();//Get the radio name

;

    public void setPTT(boolean on) {//Turn PTT on or off
		//LogExt.e(TAG, "setPTT:" );
		LogExt.d(TAG, "➡️ " + GeneralVariables.getStringFromResource(R.string.SSE_setPTT)+":" + on );
		//BaseRig.SendtoSSE(TAG + "➡️ " + GeneralVariables.getStringFromResource(R.string.SSE_setPTT)+":" + on);

        isPttOn=on;
        if (onRigStateChanged != null) {
			LogExt.d(TAG, "onRigStateChanged != null" );
            onRigStateChanged.onPttChanged(on);
        }
		else
		{
		LogExt.e(TAG, "onRigStateChanged == null" );
		}
    }

    /** Network rigs stream TX audio themselves and return its sample rate here; 0 means not one. */
    protected int networkAudioSampleRate() {
        return 0;
    }

    /** Builds this message's waveform at the rig's network sample rate and hands it to the connector. */
    public void sendWaveData(Ft8Message message, AudioDelivery delivery) {
        int rate = networkAudioSampleRate();
        if (rate == 0 || getConnector() == null) return;
        float[] data = radio.yl3ask.ft8yl.Ft8DecodedMessage.generateFt8(message, message.freq_hz, rate,
                message.signalFormat == radio.yl3ask.ft8yl.FT8Common.FT4_MODE);
        if (data == null) {
            setPTT(false);
            return;
        }
        if (delivery.active()) getConnector().sendWaveData(data, delivery);
    }

    public long getFreq() {
        return freq;
    }
	

    public void setFreq(long freq) {
        if (freq == this.freq) return;
        if (freq == 0) return;
        if (freq == -1) return;
		
		//GeneralVariables.sendToSSE("Set freq:"+freq + " "+TAG);
		SSE_setFreqToRig(TAG , String.valueOf(freq) );
	
		
        mutableFrequency.postValue(freq);
        this.freq = freq;
        if (onRigStateChanged != null) {
            onRigStateChanged.onFreqChanged(freq);
        }
    }

    /** Attach a connector whose CAT receive stream is owned by a Hamlib session. */
    public void attachExclusiveConnector(BaseRigConnector connector) {
        this.connector = connector;
        if (connector != null) connector.setOnRigStateChanged(onRigStateChanged);
    }

    public void setConnector(BaseRigConnector connector) {
        this.connector = connector;

        this.connector.setOnRigStateChanged(onRigStateChanged);
        this.connector.setOnConnectReceiveData(new OnConnectReceiveData() {
            @Override
            public void onData(byte[] data) {
                if (radio.yl3ask.ft8yl.BuildConfig.DEBUG) SendtoSSE("⬅️ RX [" + bytesToHex(data) + "]");
                onReceiveData(data);
            }
        });
    }

    public void setControlMode(int mode) {
        controlMode = mode;
        if (connector != null) {
            connector.setControlMode(mode);
        }
    }

    public int getControlMode() {
        return controlMode;
    }

    public static String byteToStr(byte[] data) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            s.append(String.format("%02x ", data[i] & 0xff));
        }
        return s.toString();
    }

    public BaseRigConnector getConnector() {
        return connector;
    }

    protected final void meterWarning(int messageId) {
        OnRigStateChanged observer = onRigStateChanged;
        if (observer != null) observer.onMeterWarning(messageId);
    }

    public OnRigStateChanged getOnRigStateChanged() {
        return onRigStateChanged;
    }

    public void setOnRigStateChanged(OnRigStateChanged onRigStateChanged) {
        this.onRigStateChanged = onRigStateChanged;
    }

    public int getCivAddress() {
        return civAddress;
    }

    public void setCivAddress(int civAddress) {
        this.civAddress = civAddress;
    }

    public int getBaudRate() {
        return baudRate;
    }

    public void setBaudRate(int baudRate) {
        this.baudRate = baudRate;
    }

    public boolean isPttOn() {
        return isPttOn;
    }


    /** Rigs without their own teardown are unkeyed here, before the connector closes. */
    public void onDisconnecting() {
        if (!isPttOn()) return;
        try { setPTT(false); }
        catch (RuntimeException error) { LogExt.e(TAG, "Could not release PTT on disconnect: " + error.getMessage()); }
    }
	
	public void setTimeToRig( String timeStr)//Set the radio time
	{
		//this.SendtoSSE(TAG + "➡️"+ GeneralVariables.getStringFromResource(R.string.sse_setTimeToRig) +":"+timeStr);
		LogExt.i(TAG, "➡️"+ GeneralVariables.getStringFromResource(R.string.sse_setTimeToRig) +":"+timeStr );
	}
	
	public void SSE_onPttChanged(String tag, boolean onOff)// Current PTT state
	{
		String state = onOff ? "ON" : "Off";
		LogExt.d(TAG, "➡️"+ GeneralVariables.getStringFromResource(R.string.SSE_onPttChanged)+":" + state );
		//SendtoSSE( tag + "ℹ️ "+ GeneralVariables.getStringFromResource(R.string.SSE_onPttChanged)+":" + state  ); 
	}
	
	public void SSE_onFreqChanged(String tag, long freq)// Current frequency
	{
		LogExt.i(TAG,  String.format(GeneralVariables.getStringFromResource(R.string.SSE_onFreqChanged))
                    + ":"+String.valueOf(freq/1000000f) +" MHz" );
		//SendtoSSE( tag + " ℹ️"+String.format(GeneralVariables.getStringFromResource(R.string.SSE_onFreqChanged))
        //            + ":"+String.valueOf(freq/1000000f) +" MHz"  ); 
					
		GeneralVariables.SendtoSSE_field("freq",String.valueOf(freq/1000000f) +" MHz"  );	
					
	}
	
	public void SSE_readFreqFromRig(String tag , byte[] cmdBytes )
	{
		//SendtoSSE( tag +"️➡️"+ GeneralVariables.getStringFromResource(R.string.sse_read_freq) + ":" , cmdBytes ); // ➡️Read frequency
		LogExt.i(tag , "️➡️"+ GeneralVariables.getStringFromResource(R.string.sse_read_freq) + ":" + byteToStr(cmdBytes) );
	}
	
	/// Accepts a String or a Float
	public void SSE_readSwr(String tag, String rData) //⬅️Received current SWR:
	{
		//SendtoSSE( tag + "️ ℹ️" + GeneralVariables.getStringFromResource(R.string.SSE_readSwr)+":"  , rData  );
		LogExt.i(tag , "️ℹ️"+ GeneralVariables.getStringFromResource(R.string.SSE_readSwr)+":"  + rData );
		GeneralVariables.SendtoSSE_field("swr",rData);	
		
	}
	
	public void SSE_readSwr(String tag, Float swr) //⬅️Received current SWR:
	{
		SSE_readSwr(tag , String.valueOf( swr));
		//SendtoSSE( tag + "️ ⬅️" + GeneralVariables.getStringFromResource(R.string.SSE_readSwr)+":"  + String.valueOf( swr)  );
		//GeneralVariables.SendtoSSE_field("swr",String.valueOf( swr) );	
	}
	
	public void SSE_receiveData(String tag, String rData)
	{
		//SendtoSSE( tag +"⬅️" +GeneralVariables.getStringFromResource(R.string.sse_received_data)+":" + rData  ); 
		LogExt.i(tag , "️⬅️"+ GeneralVariables.getStringFromResource(R.string.sse_received_data)+":" + rData );
	}
	
	public void SSE_setFreqToRig(String tag, String freq)
	{
		//SendtoSSE( tag + "➡️"+ GeneralVariables.getStringFromResource(R.string.SSE_setFreqToRig) +":"  + freq  );
		LogExt.i(tag , "️➡️"+ GeneralVariables.getStringFromResource(R.string.SSE_setFreqToRig) +":"  + freq  );
	}
	
	public void SSE_connect(String tag)
	{
		//SendtoSSE( tag + "ℹ️ "+ GeneralVariables.getStringFromResource(R.string.SSE_connect) );     //"Connected to radio":
		LogExt.i(tag , "️➡️"+ GeneralVariables.getStringFromResource(R.string.SSE_connect) ); //"Connected to radio":
	}
	public void SSE_disConnect(String tag)
	{
		//SendtoSSE( tag + "️⚠"+ GeneralVariables.getStringFromResource(R.string.SSE_disconnect ) ); //"Disconnected from radio":
		LogExt.i(tag , "️➡️"+ GeneralVariables.getStringFromResource(R.string.SSE_disconnect ) ); //"Disconnected from radio":
	}
	
}
