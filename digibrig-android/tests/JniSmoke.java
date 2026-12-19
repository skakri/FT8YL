import radio.yl3ask.ft8yl.digibrig.DigibrigNative;
import radio.yl3ask.ft8yl.digibrig.PairingMaterial;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

public class JniSmoke {
    public static void main(String[] args) throws Exception {
        byte[] cert = Files.readAllBytes(Paths.get(args[1]));
        String token = "0123456789abcdef0123456789abcdef";
        PairingMaterial pairing = PairingMaterial.read(new ByteArrayInputStream(cert),
                new ByteArrayInputStream((token + "\n").getBytes(StandardCharsets.UTF_8)));
        if (!pairing.token().equals(token) || !Arrays.equals(pairing.certificateDer(), cert))
            throw new AssertionError("Pairing import mismatch");
        try {
            PairingMaterial.read(new ByteArrayInputStream(cert), new ByteArrayInputStream(new byte[]{1}));
            throw new AssertionError("Short token accepted");
        } catch (java.io.IOException expected) { }
        try {
            PairingMaterial.read(new ByteArrayInputStream(new byte[]{1, 2}),
                    new ByteArrayInputStream(token.getBytes(StandardCharsets.UTF_8)));
            throw new AssertionError("Invalid certificate accepted");
        } catch (java.io.IOException expected) { }
        try {
            PairingMaterial.read(new ByteArrayInputStream(cert), new ByteArrayInputStream(new byte[4097]));
            throw new AssertionError("Oversized token accepted");
        } catch (java.io.IOException expected) { }
        long session = DigibrigNative.connect(args[0], pairing.certificateDer(), pairing.token());
        try {
            if (DigibrigNative.supportsCatPtt(session)) throw new AssertionError("Legacy router advertised PTT");
            try {
                long lease = DigibrigNative.armCatPtt(session, new byte[]{2});
                DigibrigNative.sendCatPtt(session, lease, new byte[]{1});
                throw new AssertionError("PTT accepted without router watchdog");
            } catch (java.io.IOException expected) { }
            DigibrigNative.setBaud(session, 19200);
            DigibrigNative.sendSerial(session, new byte[]{1, 2, 3});
            if (!Arrays.equals(DigibrigNative.readSerial(session), new byte[]{4, 5}))
                throw new AssertionError("CAT mismatch");
            long[] path = DigibrigNative.pathStats(session);
            if (path.length != 5 || path[1] <= 0 || path[2] <= 0)
                throw new AssertionError("Invalid QUIC path counters");
            byte[] audio = new byte[960];
            Arrays.fill(audio, (byte) 17);
            DigibrigNative.sendAudio(session, audio);
            for (int i = 0; i < 7; i++) DigibrigNative.bufferAudio(session);
            float peak = 0;
            for (int i = 0; i < 5; i++) {
                float[] rendered = DigibrigNative.renderAudio(session, false);
                if (rendered.length != 120) throw new AssertionError("Wrong sample rate");
                for (float sample : rendered) peak = Math.max(peak, Math.abs(sample));
            }
            if (DigibrigNative.renderAudio(session, false).length != 0) throw new AssertionError("Expected wait for lookahead");
            try {
                DigibrigNative.setReceiveRate(session, 44100);
                throw new AssertionError("Invalid receive rate accepted");
            } catch (java.io.IOException expected) { }
            for (int rate : new int[]{12000, 48000}) {
                DigibrigNative.setReceiveRate(session, rate);
                for (int i = 0; i < 6; i++) DigibrigNative.bufferAudio(session);
                float[] pcm = DigibrigNative.renderAudio(session, rate == 48000);
                if (rate == 12000 && (pcm.length != 120 || pcm[119] != 0.5f))
                    throw new AssertionError("Wrong 12 kHz decoder samples");
                if (rate == 48000 && (pcm.length != 600 || pcm[599] != 0.5f))
                    throw new AssertionError("Missing full-rate monitor samples");
            }
            for (int expected : new int[]{23,249}) {
                byte[] row = DigibrigNative.spectrumRow(session, 7074000, 1440, 80000, 0, false);
                if (row.length != 1444 || (row[1443] & 255) != expected) throw new AssertionError("Wrong I/Q row");
            }
            DigibrigNative.spectrumRow(session, 0, 0, 0, 0, false);
            if (peak < 0.1f) throw new AssertionError("Playout returned only silence");
        } finally {
            DigibrigNative.close(session);
        }
        try {
            DigibrigNative.readSerial(session);
            throw new AssertionError("Closed session accepted");
        } catch (java.io.IOException expected) { }
    }
}
