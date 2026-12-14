package radio.yl3ask.ft8yl.icom;

public class IComWifiRig extends WifiRig {
    public IComWifiRig(String ip, int port, String userName, String password) {
        super(ip, port, userName, password);
    }

    @Override protected AudioUdp createAudioUdp() { return new IcomAudioUdp(); }
}
