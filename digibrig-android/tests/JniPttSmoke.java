import com.bg7yoz.ft8cn.digibrig.DigibrigNative;
import java.nio.file.Files;
import java.nio.file.Paths;

public class JniPttSmoke {
    public static void main(String[] args) throws Exception {
        long session = DigibrigNative.connect(args[0], Files.readAllBytes(Paths.get(args[1])),
                "0123456789abcdef0123456789abcdef");
        Thread reader = new Thread(() -> {
            try {
                while (true) DigibrigNative.readSerial(session);
            } catch (Exception expectedOnClose) {
                // Closing the session wakes the blocking reader.
            }
        });
        reader.setDaemon(true);
        reader.start();
        try {
            if (!DigibrigNative.supportsCatPtt(session)) throw new AssertionError("Missing watchdog");
            if (args.length > 2 && args[2].equals("no-ack")) {
                try {
                    DigibrigNative.startCatPtt(session, new byte[]{1, 2}, new byte[]{3, 4});
                    throw new AssertionError("Key succeeded without acknowledgment");
                } catch (java.io.IOException expected) {
                    return;
                }
            }
            for (int i = 0; i < 2; i++) {
                DigibrigNative.startCatPtt(session, new byte[]{1, 2}, new byte[]{3, 4});
                Thread.sleep(480);
                DigibrigNative.stopCatPtt(session);
            }
            Thread.sleep(300);
        } finally {
            DigibrigNative.close(session);
        }
    }
}
