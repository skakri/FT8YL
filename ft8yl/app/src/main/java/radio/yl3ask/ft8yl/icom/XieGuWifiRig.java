package radio.yl3ask.ft8yl.icom;

public class XieGuWifiRig extends WifiRig {
    public XieGuWifiRig(String ip, int port, String userName, String password) {
        super(ip, port, userName, password);
    }

    @Override protected AudioUdp createAudioUdp() { return new XieGuAudioUdp(); }
}
