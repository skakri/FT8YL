package radio.yl3ask.ft8yl.icom;

/**
 * Base class for handling the audio stream.
 * @author BGY70Z
 * @date 2023-08-26
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;

public class AudioUdp extends IcomUdpBase {
    private static final String TAG = "AudioUdp";

    public AudioUdp() {
        udpStyle = IcomUdpStyle.AudioUdp;
    }



    public void sendTxAudioData(float[] audioData, AudioDelivery delivery){}
    public void startTxAudio(){}
    public void stopTXAudio(){}
}
