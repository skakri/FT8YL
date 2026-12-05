import radio.yl3ask.ft8yl.digibrig.DigibrigNative;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.FutureTask;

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
            if (args.length > 2 && args[2].equals("cancel")) {
                FutureTask<Void> cancelledStart = new FutureTask<>(() -> {
                    try {
                        long lease = DigibrigNative.armCatPtt(session, new byte[]{3, 4});
                        DigibrigNative.sendCatPtt(session, lease, new byte[]{1, 2});
                        throw new AssertionError("Cancelled key succeeded");
                    } catch (java.io.IOException expected) {
                        // Stop invalidates the pending start.
                        return null;
                    }
                });
                Thread start = new Thread(cancelledStart);
                start.start();
                Thread.sleep(150);
                DigibrigNative.stopCatPtt(session);
                start.join(2000);
                if (start.isAlive()) throw new AssertionError("Start did not finish");
                cancelledStart.get();
                return;
            }
            if (args.length > 2 && args[2].equals("no-ack")) {
                try {
                    long lease = DigibrigNative.armCatPtt(session, new byte[]{3, 4});
                    DigibrigNative.sendCatPtt(session, lease, new byte[]{1, 2});
                    throw new AssertionError("Key succeeded without acknowledgment");
                } catch (java.io.IOException expected) {
                    return;
                }
            }
            long retiredLease = 0;
            for (int i = 0; i < 2; i++) {
                long lease = DigibrigNative.armCatPtt(session, new byte[]{3, 4});
                if (i > 0) {
                    try {
                        DigibrigNative.sendCatPtt(session, retiredLease, new byte[]{9});
                        throw new AssertionError("Retired lease sent serial bytes");
                    } catch (java.io.IOException expected) {
                        // A new lease cannot authorize delayed writes from an old lease.
                    }
                }
                DigibrigNative.sendCatPtt(session, lease, new byte[]{1, 2});
                DigibrigNative.sendCatPtt(session, lease, new byte[]{5, 6});
                Thread.sleep(480);
                DigibrigNative.stopCatPtt(session);
                retiredLease = lease;
            }
            Thread.sleep(300);
        } finally {
            DigibrigNative.close(session);
        }
    }
}
