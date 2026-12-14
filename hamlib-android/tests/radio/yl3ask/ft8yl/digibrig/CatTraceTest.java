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
        long start = System.nanoTime();
        trace.record(true, new byte[]{42});
        java.util.function.Supplier<String> frozen = trace.capture(start);
        for (int i = 0; i < 272; i++) trace.record(false, new byte[]{(byte) i});
        String[] chunks = trace.snapshot().split("\n");
        if (!frozen.get().equals("TX 2a") || chunks.length != 256 || !chunks[0].equals("RX 10") || !chunks[255].equals("RX 0f"))
            throw new AssertionError(trace.snapshot());
        Thread.sleep(80);
        trace.record(true, new byte[]{0x26});
        chunks = trace.snapshot().split("\n");
        String stalled = chunks[chunks.length - 1];
        if (!stalled.startsWith("TX 26 (+") || !stalled.endsWith(" ms)")) throw new AssertionError("stall not shown: " + stalled);
        trace.record(true, new byte[1_000_000]);
        chunks = trace.snapshot().split("\n");
        String last = chunks[chunks.length - 1];
        if (!last.startsWith("TX ") || !last.endsWith("... (1000000 bytes)") || last.length() > 125)
            throw new AssertionError("long serial chunk was not bounded");
        if (trace.snapshot().length() > 4600) throw new AssertionError("snapshot exceeded bound");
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
