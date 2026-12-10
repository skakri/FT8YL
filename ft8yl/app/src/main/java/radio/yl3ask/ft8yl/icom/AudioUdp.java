package radio.yl3ask.ft8yl.icom;
/**
 * Base class for handling the audio stream.
 * @author BGY70Z
 * @date 2023-08-26
 */

public class AudioUdp extends IcomUdpBase {
    private static final String TAG = "AudioUdp";

    public AudioUdp() {
        udpStyle = IcomUdpStyle.AudioUdp;
    }



    public void sendTxAudioData(float[] audioData){}
    public void startTxAudio(){}
    public void stopTXAudio(){}
}
