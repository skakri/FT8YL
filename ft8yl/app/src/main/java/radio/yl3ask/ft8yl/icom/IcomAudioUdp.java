package radio.yl3ask.ft8yl.icom;

/**
 * Handles the Icom audio stream, extends AudioUdp.
 * @author BGY70Z
 * @date 2023-08-26
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import java.net.DatagramPacket;
import java.util.concurrent.locks.LockSupport;

public class IcomAudioUdp extends AudioUdp {
    /** Use the bridge worker for the entire waveform, including leading and trailing silence. */
    @Override
    public void sendTxAudioData(float[] samples, AudioDelivery delivery) {
        if (samples == null || samples.length == 0) return;
        int size = IComPacketTypes.TX_BUFFER_SIZE;
        int packets = (samples.length + size - 1) / size;
        delivery.expect(packets);
        long nextPacket = System.nanoTime();
        for (int i = 0; i < samples.length / size + 8; i++) {
            if (!isPttOn || !delivery.active() || Thread.currentThread().isInterrupted()) return;
            int offset = (i - 4) * size;
            boolean payload = offset >= 0 && offset < samples.length;
            byte[] bytes = new byte[size * 2];
            if (payload) {
                float volume = radio.yl3ask.ft8yl.AppContext.settings().getCurrent().volume;
                for (int j = 0; j < size && offset + j < samples.length; j++) {
                    float sample = Math.max(-1f, Math.min(1f, samples[offset + j]));
                    short pcm = (short) (sample * 32767.0);
                    System.arraycopy(IComPacketTypes.shortToBigEndian((short) (pcm * volume)),
                            0, bytes, 2 * j, 2);
                }
            }
            sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(bytes,
                    (short) 0, localId, remoteId, innerSeq++), payload ? delivery : null);
            nextPacket += 20_000_000L;
            LockSupport.parkNanos(nextPacket - System.nanoTime());
        }
    }

    @Override
    public void onDataReceived(DatagramPacket packet, byte[] data) {
        super.onDataReceived(packet, data);
        //Received data is at 12000 sample rate
        if (!IComPacketTypes.AudioPacket.isAudioPacket(data)) return;
        byte[] audioData = IComPacketTypes.AudioPacket.getAudioData(data);
        if (onStreamEvents != null) {
            onStreamEvents.OnReceivedAudioData(audioData);
        }
    }
}
