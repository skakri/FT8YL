package radio.yl3ask.ft8yl.icom;

/**
 * Handles the Icom audio stream, extends AudioUdp.
 * @author BGY70Z
 * @date 2023-08-26
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;

import java.net.DatagramPacket;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class IcomAudioUdp extends AudioUdp {
    private static final String TAG = "IcomAudioUdp";


    private final ExecutorService doTXThreadPool =Executors.newCachedThreadPool();
    /** Bumped per transmission: a stream from a cancelled transmission stops when a new one starts. */
    private final java.util.concurrent.atomic.AtomicInteger txGeneration = new java.util.concurrent.atomic.AtomicInteger();


    @Override
    public void sendTxAudioData(float[] audioData, AudioDelivery delivery) {
        if (audioData == null || audioData.length == 0) return;

        short[] temp=new short[audioData.length];
        //Incoming audio is LPCM, 32-bit float, 12000Hz
        //Icom audio format is LPCM 16-bit int, 12000Hz
        //Convert float to 16-bit int
        for (int i = 0; i < audioData.length; i++) {
            float x = audioData[i];
            if (x > 1.0)
                x = 1.0f;
            else if (x < -1.0)
                x = -1.0f;
            temp[i] = (short)  (x * 32767.0);
        }
        doTXThreadPool.execute(new DoTXAudioRunnable(this, temp, txGeneration.incrementAndGet(), delivery));
    }
    private static class DoTXAudioRunnable implements Runnable{
        final IcomAudioUdp icomAudioUdp;
        final short[] audioData; // LPCM 16-bit, 12000 Hz
        final int generation;
        final AudioDelivery delivery;

        DoTXAudioRunnable(IcomAudioUdp icomAudioUdp, short[] audioData, int generation, AudioDelivery delivery) {
            this.delivery = delivery;
            this.icomAudioUdp = icomAudioUdp;
            this.audioData = audioData;
            this.generation = generation;
        }

        @Override
        public void run() {
            if (audioData == null || audioData.length == 0) return;

            final int partialLen = IComPacketTypes.TX_BUFFER_SIZE * 2;//Packet length
            //Convert to bytes, little-endian

            //byte[] data = new byte[audioData.length * 2 + partialLen * 4];//Pad with some silence before and after, 20ms*2 each, 80ms total
            //Silence is sent first: the check in the i loop handles leading silence, the check in the j loop sends trailing silence
            byte[] audioPacket = new byte[partialLen];
            // Absolute 20 ms schedule: sleeping per packet would drift, spinning burns a core.
            int packets = (audioData.length + IComPacketTypes.TX_BUFFER_SIZE - 1) / IComPacketTypes.TX_BUFFER_SIZE;
            // The first four packets are silence. Each iteration builds the next payload.
            delivery.expect(packets);
            long nextPacket = System.nanoTime();
            for (int i = 0; i < (audioData.length / IComPacketTypes.TX_BUFFER_SIZE) + 8; i++) {//6 extra periods, 3 before and 3+ after
                if (!icomAudioUdp.isPttOn || icomAudioUdp.txGeneration.get() != generation) break;

                icomAudioUdp.sendTrackedPacket(IComPacketTypes.AudioPacket.getTxAudioPacket(audioPacket
                        , (short) 0, icomAudioUdp.localId, icomAudioUdp.remoteId, icomAudioUdp.innerSeq),
                        i >= 4 && i < 4 + packets ? delivery : null);
                icomAudioUdp.innerSeq++;

                Arrays.fill(audioPacket,(byte)0x00);
                float volume = radio.yl3ask.ft8yl.AppContext.settings().getCurrent().volume;
                if (i>=3) {//Let the first two empty packets go out
                    for (int j = 0; j < IComPacketTypes.TX_BUFFER_SIZE; j++) {
                        if ((i-3) * IComPacketTypes.TX_BUFFER_SIZE + j < audioData.length) {
                            System.arraycopy(IComPacketTypes.shortToBigEndian((short)
                                            (audioData[(i-3) * IComPacketTypes.TX_BUFFER_SIZE + j]
                                                    * volume))//Scale by the volume ratio
                                    , 0, audioPacket, j * 2, 2);
                        }
                    }
                }
                nextPacket += 20_000_000L;
                java.util.concurrent.locks.LockSupport.parkNanos(nextPacket - System.nanoTime());
            }
            Log.d(TAG, "run: audio sent" );
            Thread.currentThread().interrupt();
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
