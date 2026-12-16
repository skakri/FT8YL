package radio.yl3ask.ft8yl.icom;

/**
 * Handles the Xiegu audio stream, extends AudioUdp.
 *
 * @author BGY70Z
 * @date 2023-08-26
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;

import java.net.DatagramPacket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class XieGuAudioUdp extends AudioUdp {
    private static final String TAG = "XieGuAudioUdp";

    private final ExecutorService doTXThreadPool = Executors.newCachedThreadPool();
//    private final DoTXAudioRunnable doTXAudioRunnable = new DoTXAudioRunnable(this);


    private final AudioRunnable audioRunnable = new AudioRunnable(this);
    private boolean audioIsRunning = false;
    //private DatagramPacket packet;
    //private byte[] data;

    @Override
    public void sendTxAudioData(float[] audioData, AudioDelivery delivery) {
        if (audioData == null || audioData.length == 0) return;

        short[] temp = new short[audioData.length];//12000
        //Incoming audio is LPCM, 32-bit float, 12000Hz
        //Convert float to 16-bit int
        for (int i = 0; i < audioData.length; i++) {
            float x = audioData[i];
            if (x > 0.999999f)
                temp[i] = 32767;
            else if (x < -0.999999f)
                temp[i] = -32766;
            else
                temp[i] = (short) (x * 32767.0);
        }

        audioRunnable.setAudioData(temp, delivery);
        //doTXAudioRunnable.audioData = temp;
        //doTXThreadPool.execute(doTXAudioRunnable);
    }

    @Override
    public void startTxAudio() {
        if (!audioIsRunning) {
            audioIsRunning = true;
            doTXThreadPool.execute(audioRunnable);

        }
    }


    @Override
    public void stopTXAudio() {
        audioIsRunning = false;
        audioRunnable.stop();
    }


    private static class AudioRunnable implements Runnable {
        private final int partialLen = (int) (IComPacketTypes.AUDIO_SAMPLE_RATE * 0.02);//Packet length for 20ms
        private final byte[] audioPacket = new byte[partialLen * 2];
        private final byte[] ft8Audio = new byte[15 * IComPacketTypes.AUDIO_SAMPLE_RATE * 2];//15 s, sample rate * 2 (16-bit, so 2x)
        private int index = 0;
        private int audioBytes;
        private AudioDelivery delivery;
        XieGuAudioUdp audioUdp;
        private boolean isRunning = true;

        public AudioRunnable(XieGuAudioUdp audioUdp) {

            this.audioUdp = audioUdp;
            Log.e(TAG, "AudioRunnable: create runnable");
        }

        public synchronized void setAudioData(short[] audioData, AudioDelivery delivery) {
            audioBytes = audioData.length * 2;
            delivery.expect((audioBytes + audioPacket.length - 1) / audioPacket.length);
            this.delivery = delivery;
            java.util.Arrays.fill(ft8Audio, (byte) 0);
            float volume = radio.yl3ask.ft8yl.AppContext.settings().getCurrent().volume;
            for (int i = 0; i < audioData.length; i++) {
                System.arraycopy(IComPacketTypes.shortToBigEndian((short)
                                (audioData[i]
                                        * volume))//Scale by the volume ratio
                        , 0, ft8Audio, i * 2, 2);
            }
            index = 0;

        }

        @Override
        public void run() {
            while (isRunning) {
                long now = System.currentTimeMillis() - 1;//Get current time
                AudioDelivery packet = null;
                synchronized (this) {
                    if (audioUdp.isPttOn) {
                        System.arraycopy(ft8Audio, index, audioPacket, 0, audioPacket.length);
                        packet = delivery;
                        index += audioPacket.length;
                        if (index >= audioBytes) delivery = null;
                        if (index >= ft8Audio.length) index = 0;
                    }
                }
                audioUdp.sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(audioPacket,
                        (short) 0, audioUdp.localId, audioUdp.remoteId, audioUdp.innerSeq), packet);
                audioUdp.innerSeq++;
                while (isRunning) {
                    if (System.currentTimeMillis() - now >= 21) {//20 ms period
                        break;
                    }
                }
            }
        }

        public void stop() {
            isRunning = false;
        }
    }
//
//    private static class DoTXAudioRunnable implements Runnable {
//        XieGuAudioUdp audioUdp;
//        short[] audioData;//Incoming audio is LPCM 16-bit int, 12000Hz
//
//        public DoTXAudioRunnable(XieGuAudioUdp audioUdp) {
//            this.audioUdp = audioUdp;
//        }
//
//        @Override
//        public void run() {
//            if (audioData == null) return;
//
//            final int partialLen = (int) (IComPacketTypes.AUDIO_SAMPLE_RATE * 0.02);//Packet length for 20ms
//
//            //Convert to bytes, little-endian
//            //Silence is sent first: the check in the i loop handles leading silence, the check in the j loop sends trailing silence
//            byte[] audioPacket = new byte[partialLen * 2];
//            for (int i = 0; i < (audioData.length / partialLen) + 8; i++) {//6 extra periods, 3 before and 3+ after
//                if (!audioUdp.isPttOn) break;
//                long now = System.currentTimeMillis() - 1;//Get current time
//
//                audioUdp.sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(audioPacket
//                        , (short) 0, audioUdp.localId, audioUdp.remoteId, audioUdp.innerSeq));
//                audioUdp.innerSeq++;
//
//                Arrays.fill(audioPacket, (byte) 0x00);
//                if (i >= 3) {//Let the first two empty packets go out
//                    for (int j = 0; j < partialLen; j++) {
//                        if ((i - 3) * partialLen + j < audioData.length) {
//                            System.arraycopy(IComPacketTypes.shortToBigEndian((short)
//                                            (audioData[(i - 3) * partialLen + j]
//                                                    * GeneralVariables.volumePercent))//Scale by the volume ratio
//                                    , 0, audioPacket, j * 2, 2);
//                        }
//                    }
//                }
//                while (audioUdp.isPttOn) {
//                    if (System.currentTimeMillis() - now >= 21) {//20 ms period
//                        break;
//                    }
//                }
//            }
//            Log.d(TAG, "run: audio sent!!");
//            Thread.currentThread().interrupt();
//        }
//
//    }

    /**
     * Audio data received from the radio
     *
     * @param packet packet
     * @param data   data
     */
    @Override
    public void onDataReceived(DatagramPacket packet, byte[] data) {
        super.onDataReceived(packet, data);
        if (IComPacketTypes.CONTROL_SIZE == data.length) {
            if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_READY) {
                startTxAudio();
            }
        }
        if (!IComPacketTypes.AudioPacket.isAudioPacket(data)) return;
        byte[] audioData = IComPacketTypes.AudioPacket.getAudioData(data);
        if (onStreamEvents != null) {
            onStreamEvents.OnReceivedAudioData(audioData);
        }
    }


}
