package radio.yl3ask.ft8yl.icom;

/**
 * Icom radio operation in WiFi mode.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.icom.IcomUdpBase.IcomUdpStyle;

import java.io.IOException;

public abstract class WifiRig {
    public interface OnDataEvents {
        void onRunError(String message);
        void onReceivedCivData(byte[] data);

        void onReceivedWaveData(byte[] data);
    }

    public ControlUdp controlUdp;
    public volatile AudioTrack audioTrack = null;
    public final String ip;
    public final int port;
    public final String userName;
    public final String password;
    public volatile boolean opened = false;
    public boolean isPttOn = false;

    public OnDataEvents onDataEvents;


    public WifiRig(String ip, int port, String userName, String password) {
        this.ip = ip;
        this.port = port;
        this.userName = userName;
        this.password = password;
    }


    protected abstract AudioUdp createAudioUdp();

    public synchronized void start() {
        if (opened) return;
        opened=true;
        openAudio();//Open audio
        controlUdp = new ControlUdp(userName, password, ip, port);
        controlUdp.openChannels(createAudioUdp());

        //Set up events: handle radio state and receive audio data from the radio
        controlUdp.setOnStreamEvents(new IcomUdpBase.OnStreamEvents() {
            @Override
            public void OnReceivedIAmHere(byte[] data) {

            }

            @Override
            public void OnReceivedCivData(byte[] data) {
                if (onDataEvents!=null){
                    onDataEvents.onReceivedCivData(data);
                }
            }

            @Override
            public void OnReceivedAudioData(byte[] audioData) {
                if (onDataEvents!=null){
                    onDataEvents.onReceivedWaveData(audioData);
                }
                AudioTrack track = audioTrack;
                if (track != null) track.write(audioData, 0, audioData.length, AudioTrack.WRITE_NON_BLOCKING);
            }

            @Override
            public void OnUdpSendIOException(IcomUdpStyle style,IOException e) {
                fail(String.format(GeneralVariables.getStringFromResource(
                        R.string.network_exception),IcomUdpBase.getUdpStyle(style),e.getMessage()));
            }

            @Override
            public void OnLoginResponse(boolean authIsOK) {
                if (authIsOK) android.util.Log.i("WifiRig", "Radio login succeeded");
                else fail(GeneralVariables.getStringFromResource(R.string.loging_failed));
            }

        });
        controlUdp.openStream();//Open the port
        controlUdp.startAreYouThereTimer();//Start connecting to the radio
    }

    private void fail(String message) {
        // The session closes all streams together. Never drain the UDP writer from its own callback.
        if (opened && onDataEvents != null) onDataEvents.onRunError(message);
    }

    public synchronized void setPttOn(boolean on) {
        if (on && !opened) return;
        isPttOn=on;
        controlUdp.civUdp.sendPttAction(on);
        controlUdp.audioUdp.isPttOn=on;
    }

    public void sendCivData(byte[] data){
        controlUdp.sendCivData(data);
    }

    public void sendWaveData(float[] data, AudioDelivery delivery){//Send audio data to the radio
        controlUdp.sendWaveData(data, delivery);
    }

    /**
     * Close all connections and audio
     */
    public synchronized void close() {
        if (!opened) return;
        // A failed send can re-enter close() synchronously.
        opened = false;
        if (isPttOn) {
            try { setPttOn(false); } catch (RuntimeException ignored) { }
            isPttOn = false;
        }
        try {
            if (controlUdp != null) controlUdp.closeAll();
        } finally {
            closeAudio();
        }
    }
    /**
     * Open audio in stream mode; play data as the audio stream arrives
     */
    public void openAudio() {
        if (audioTrack != null) closeAudio();

        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat myFormat = new AudioFormat.Builder().setSampleRate(IComPacketTypes.AUDIO_SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        int mySession = 0;

        audioTrack = new AudioTrack(attributes, myFormat
                , IComPacketTypes.AUDIO_SAMPLE_RATE * 4, AudioTrack.MODE_STREAM
                , mySession);
        audioTrack.play();
    }

    /**
     * Close audio
     */
    public void closeAudio() {
        if (audioTrack != null) {
            AudioTrack track = audioTrack;
            audioTrack = null;
            try { track.stop(); } finally { track.release(); }
        }
    }

    public void setOnDataEvents(OnDataEvents onDataEvents) {
        this.onDataEvents = onDataEvents;
    }
}
