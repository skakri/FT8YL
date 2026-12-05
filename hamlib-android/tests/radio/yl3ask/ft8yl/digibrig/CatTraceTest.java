package radio.yl3ask.ft8yl.digibrig;

import java.util.concurrent.atomic.AtomicReference;

public final class CatTraceTest {
    public static void main(String[] args) throws Exception {
        CatTrace trace = new CatTrace();
        trace.record(true, null);
        trace.record(false, new byte[0]);
        if (!trace.snapshot().isEmpty()) throw new AssertionError("empty chunk recorded");
        byte[] reusable = {(byte) 0xfe, 0x02};
        trace.record(true, reusable);
        reusable[0] = 0;
        trace.record(false, new byte[]{(byte) 0xff});
        if (!trace.snapshot().equals("TX fe02\nRX ff")) throw new AssertionError(trace.snapshot());
        for (int i = 0; i < 20; i++) trace.record(false, new byte[]{(byte) i});
        String[] chunks = trace.snapshot().split("\n");
        if (chunks.length != 16 || !chunks[0].equals("RX 04") || !chunks[15].equals("RX 13"))
            throw new AssertionError(trace.snapshot());
        trace.record(true, new byte[1_000_000]);
        chunks = trace.snapshot().split("\n");
        String last = chunks[chunks.length - 1];
        if (!last.startsWith("TX ") || !last.endsWith("... (1000000 bytes)") || last.length() > 125)
            throw new AssertionError("long serial chunk was not bounded");
        if (trace.snapshot().length() > 2300) throw new AssertionError("snapshot exceeded bound");
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread writer = new Thread(() -> {
            try { for (int i = 0; i < 2000; i++) trace.record((i & 1) == 0, new byte[]{(byte) i}); }
            catch (Throwable failure) { error.set(failure); }
        });
        writer.start();
        for (int i = 0; i < 2000; i++) trace.snapshot();
        writer.join();
        if (error.get() != null) throw new AssertionError(error.get());
    }
}
