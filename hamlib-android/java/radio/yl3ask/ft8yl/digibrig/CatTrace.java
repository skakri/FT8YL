package radio.yl3ask.ft8yl.digibrig;

import java.util.Arrays;

/** A bounded snapshot of recent raw serial chunks, never QUIC or pairing data. */
public final class CatTrace {
    private static final int CAPACITY = 256; // full split verification can exceed 100 chunks
    private static final long SHOWN_GAP_NANOS = 50_000_000; // normal exchanges are faster; show only stalls
    private static final int MAX_CHUNK_BYTES = 48;
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final class Chunk {
        final boolean outbound;
        final int length;
        final byte[] prefix;
        final long atNanos = System.nanoTime();
        Chunk(boolean outbound, byte[] bytes) {
            this.outbound = outbound;
            length = bytes.length;
            prefix = Arrays.copyOf(bytes, Math.min(bytes.length, MAX_CHUNK_BYTES));
        }
    }
    private final Chunk[] chunks = new Chunk[CAPACITY];
    private int next;
    private int count;

    /** The input array may be reused by its owner after this returns. */
    public synchronized void record(boolean outbound, byte[] bytes) {
        if (bytes == null || bytes.length == 0) return;
        chunks[next] = new Chunk(outbound, bytes);
        next = (next + 1) % CAPACITY;
        if (count < CAPACITY) count++;
    }

    /** A chunk is a transport read/write, not necessarily a complete CAT frame. */
    public String snapshot() { return capture(0).get(); }

    /** Freeze references only. Hex formatting runs off the radio thread. */
    public synchronized java.util.function.Supplier<String> capture(long since) {
        Chunk[] copy = new Chunk[count];
        int size = 0;
        int first = (next - count + CAPACITY) % CAPACITY;
        for (int i = 0; i < count; i++) {
            Chunk chunk = chunks[(first + i) % CAPACITY];
            if (since == 0 || chunk.atNanos - since >= 0) copy[size++] = chunk;
        }
        int length = size;
        return () -> format(copy, length);
    }

    private static String format(Chunk[] copy, int size) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < size; i++) {
            Chunk chunk = copy[i];
            if (i != 0) text.append('\n');
            text.append(chunk.outbound ? "TX " : "RX ");
            for (byte value : chunk.prefix) {
                int octet = value & 0xff;
                text.append(HEX[octet >>> 4]).append(HEX[octet & 15]);
            }
            if (chunk.length > chunk.prefix.length)
                text.append("... (").append(chunk.length).append(" bytes)");
            if (i != 0) {
                long gap = chunk.atNanos - copy[i - 1].atNanos;
                if (gap >= SHOWN_GAP_NANOS) text.append(" (+").append(gap / 1_000_000).append(" ms)");
            }
        }
        return text.toString();
    }
}
