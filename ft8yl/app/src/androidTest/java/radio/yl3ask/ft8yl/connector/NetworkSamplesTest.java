package radio.yl3ask.ft8yl.connector;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import radio.yl3ask.ft8yl.AppContext;
import radio.yl3ask.ft8yl.flex.FlexRadio;
import radio.yl3ask.ft8yl.flex.RadioUdpClient;
import radio.yl3ask.ft8yl.icom.AudioUdp;
import radio.yl3ask.ft8yl.icom.IComPacketTypes;
import radio.yl3ask.ft8yl.icom.IcomAudioUdp;
import radio.yl3ask.ft8yl.icom.IcomUdpClient;
import radio.yl3ask.ft8yl.icom.XieGuAudioUdp;
import static org.junit.Assert.*;

/** Exercise the packetizers without opening a network connection. */
public class NetworkSamplesTest {
    private static float[] ramp(int size) {
        float[] samples = new float[size];
        for (int i = 0; i < size; i++) samples[i] = (i - 120) / 512f;
        return samples;
    }

    @Test public void flexStereoOrderAndPartialPacket() throws Exception {
        FlexRadio radio = new FlexRadio();
        List<byte[]> packets = new ArrayList<>();
        RadioUdpClient client = new RadioUdpClient(0) {
            @Override public void sendData(byte[] data, String ip, int port, AudioDelivery delivery) {
                packets.add(data);
                delivery.packetSent();
            }
        };
        java.lang.reflect.Field stream = FlexRadio.class.getDeclaredField("streamClient");
        stream.setAccessible(true);
        stream.set(radio, client);
        radio.isPttOn = true;
        AudioDelivery delivery = new AudioDelivery();
        float[] samples = ramp(257);
        radio.sendWaveData(samples, delivery);
        assertTrue(delivery.complete());
        assertEquals(3, packets.size());
        int index = 0;
        for (byte[] packet : packets) {
            ByteBuffer data = ByteBuffer.wrap(packet);
            data.position(28);
            while (data.hasRemaining()) {
                float expected = index < samples.length ? samples[index] : 0f;
                assertEquals(expected, data.getFloat(), 0f);
                assertEquals(expected, data.getFloat(), 0f);
                index++;
            }
        }
        assertEquals(384, index);
    }

    @Test public void icomPcmOrderAndPartialPacket() throws Exception {
        checkPcm(new IcomAudioUdp());
    }

    @Test public void xieguRestartsWithSilenceAndNoOldSamples() throws Exception {
        XieGuAudioUdp audio = new XieGuAudioUdp();
        checkPcm(audio);
        checkPcm(audio);
    }

    private void checkPcm(AudioUdp audio) throws Exception {
        LinkedBlockingQueue<byte[]> packets = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<byte[]> silence = new LinkedBlockingQueue<>();
        audio.udpClient = new IcomUdpClient() {
            @Override public void sendData(byte[] data, String ip, int port, AudioDelivery delivery) {
                if (delivery != null) {
                    delivery.packetSent();
                    packets.add(IComPacketTypes.AudioPacket.getAudioData(data));
                } else {
                    silence.add(IComPacketTypes.AudioPacket.getAudioData(data));
                }
            }
        };
        audio.isPttOn = true;
        AudioDelivery delivery = new AudioDelivery();
        float[] samples = ramp(481);
        float volume = AppContext.preferences().volume;
        audio.startTxAudio();
        try {
            if (audio instanceof XieGuAudioUdp)
                assertArrayEquals(new byte[480], silence.poll(2, TimeUnit.SECONDS));
            audio.sendTxAudioData(samples, delivery);
            int index = 0;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (index < samples.length && System.nanoTime() < deadline) {
                byte[] packet = packets.poll(2, TimeUnit.SECONDS);
                assertNotNull(packet);
                ByteBuffer data = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
                while (data.hasRemaining()) {
                    short pcm = index < samples.length ? (short) (samples[index] * 32767.0) : 0;
                    assertEquals((short) (pcm * volume), data.getShort());
                    index++;
                }
            }
            assertEquals(720, index);
            assertTrue(delivery.complete());
            assertArrayEquals(new byte[480], silence.poll(2, TimeUnit.SECONDS));
        } finally {
            audio.stopTXAudio();
        }
    }
}
