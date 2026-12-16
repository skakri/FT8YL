package radio.yl3ask.ft8yl.connector;
/**
 * Connector for ICom network mode.
 * Note: ICom network audio packets are Int, they need converting to Float
 *
 * @author BGY70Z
 * @date 2023-08-19
 */


import radio.yl3ask.ft8yl.icom.WifiRig;

public class IComWifiConnector extends WifiConnector{
    private static final String TAG = "IComWifiConnector";

    public IComWifiConnector(int controlMode,WifiRig wifiRig) {
        super(controlMode,wifiRig);

        this.wifiRig.setOnDataEvents(new WifiRig.OnDataEvents() {
            @Override public void onRunError(String message) {
                getOnConnectorStateChanged().onRunError(message);
            }

            @Override
            public void onReceivedCivData(byte[] data) {
                if (getOnConnectReceiveData()!=null){
                    getOnConnectReceiveData().onData(data);
                }
                if (onWifiDataReceived!=null) {
                    onWifiDataReceived.OnCivReceived(data);
                }
            }

            @Override
            public void onReceivedWaveData(byte[] data) {//Audio data received event, convert audio data to float.
                if (onWifiDataReceived!=null){
                    float[] waveFloat=new float[data.length/2];
                    for (int i = 0; i <waveFloat.length ; i++) {
                        waveFloat[i]=readShortBigEndianData(data,i*2)/32768.0f;
                    }
                    onWifiDataReceived.OnWaveReceived(waveFloat.length,waveFloat);
                }
            }
        });
    }


}
