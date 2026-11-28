import com.bg7yoz.ft8cn.digibrig.DigibrigNative;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

public class JniSmoke {
    public static void main(String[] args) throws Exception {
        byte[] cert = Files.readAllBytes(Paths.get(args[1]));
        long session = DigibrigNative.connect(args[0], cert, "0123456789abcdef0123456789abcdef");
        try {
            DigibrigNative.setBaud(session, 19200);
            DigibrigNative.sendSerial(session, new byte[]{1, 2, 3});
            if (!Arrays.equals(DigibrigNative.readSerial(session), new byte[]{4, 5}))
                throw new AssertionError("CAT mismatch");
            byte[] audio = new byte[960];
            Arrays.fill(audio, (byte) 17);
            DigibrigNative.sendAudio(session, audio);
            byte[] received = DigibrigNative.readAudio(session);
            if (received.length != 964 || received[3] != 7 || received[4] != 42)
                throw new AssertionError("Audio mismatch");
            for (int i = 0; i < 5; i++) DigibrigNative.bufferAudio(session);
            float peak = 0;
            for (int i = 0; i < 5; i++) {
                float[] rendered = DigibrigNative.renderAudio(session);
                if (rendered.length != 120) throw new AssertionError("Wrong sample rate");
                for (float sample : rendered) peak = Math.max(peak, Math.abs(sample));
            }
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
