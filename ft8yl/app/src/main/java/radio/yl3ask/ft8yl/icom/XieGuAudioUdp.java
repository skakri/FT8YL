package radio.yl3ask.ft8yl.icom;

/**
 * Handles the Xiegu audio stream, extends AudioUdp.
 *
 * @author BGY70Z
 * @date 2023-08-26
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import java.net.DatagramPacket;
import java.util.concurrent.locks.LockSupport;

public class XieGuAudioUdp extends AudioUdp {
    private static final int SAMPLES = IComPacketTypes.AUDIO_SAMPLE_RATE / 50;
    private static final byte[] SILENCE = new byte[SAMPLES * 2];
    private Thread sender;
    private boolean stopped;
    private AudioDelivery delivery;
    private byte[] audio;
    private int index;

    @Override public void sendTxAudioData(float[] samples, AudioDelivery next) {
        if (samples == null || samples.length == 0 || !next.active()) return;
        int packets = (samples.length + SAMPLES - 1) / SAMPLES;
        byte[] bytes = new byte[packets * SILENCE.length];
        float volume = radio.yl3ask.ft8yl.AppContext.settings().getCurrent().volume;
        for (int i = 0; i < samples.length; i++) {
            float x = samples[i];
            short pcm = x > 0.999999f ? 32767 : x < -0.999999f ? -32766 : (short) (x * 32767.0);
            System.arraycopy(IComPacketTypes.shortToBigEndian((short) (pcm * volume)), 0, bytes, 2 * i, 2);
        }
        synchronized (this) {
            if (sender == null || !next.active() || (delivery != null && delivery.active())) return;
            next.expect(packets);
            audio = bytes;
            index = 0;
            delivery = next;
        }
    }

    /** Xiegu expects a continuous 20 ms stream, including silence between transmissions. */
    @Override public synchronized void startTxAudio() {
        if (sender != null) return;
        stopped = false;
        sender = new Thread(this::stream, "xiegu-audio");
        sender.start();
    }

    @Override public synchronized void stopTXAudio() {
        stopped = true;
        if (sender != null) sender.interrupt();
        sender = null;
        audio = null;
        delivery = null;
    }

    private void stream() {
        while (!Thread.currentThread().isInterrupted()) {
            long next = System.nanoTime() + 20_000_000L;
            synchronized (this) {
                if (Thread.currentThread() != sender) return;
                byte[] bytes = SILENCE;
                AudioDelivery packet = null;
                if (delivery != null) {
                    if (isPttOn && delivery.active()) {
                        packet = delivery;
                        bytes = java.util.Arrays.copyOfRange(audio, index, index + SILENCE.length);
                        index += SILENCE.length;
                    }
                    if (packet == null || index == audio.length) {
                        delivery = null;
                        audio = null;
                    }
                }
                sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(bytes,
                        (short) 0, localId, remoteId, innerSeq++), packet);
            }
            LockSupport.parkNanos(next - System.nanoTime());
        }
    }

    @Override public void openStream() {
        synchronized (this) { stopped = false; }
        super.openStream();
    }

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
                synchronized (this) {
                    if (!stopped) startTxAudio();
                }
            }
        }
        if (!IComPacketTypes.AudioPacket.isAudioPacket(data)) return;
        byte[] audioData = IComPacketTypes.AudioPacket.getAudioData(data);
        if (onStreamEvents != null) {
            onStreamEvents.OnReceivedAudioData(audioData);
        }
    }


}
