package com.bg7yoz.ft8cn.digibrig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Read-only CI-V checks. Fail closed if the selected transmit dial is unknown. */
public final class CivTransmitGuard {
    public interface Sender { void send(byte[] bytes) throws IOException; }
    private final Object lock = new Object();
    private final ByteArrayOutputStream frame = new ByteArrayOutputStream();
    private int waitingCommand = -1;
    private int waitingAddress;
    private byte[] response;

    public void receive(byte[] data) {
        synchronized (lock) {
            for (byte b : data) {
                if (frame.size() >= 128) frame.reset();
                frame.write(b);
                if ((b & 255) != 0xfd) continue;
                byte[] candidate = frame.toByteArray();
                frame.reset();
                for (int i = 0; i + 5 < candidate.length; i++) {
                    if ((candidate[i] & 255) == 0xfe && (candidate[i+1] & 255) == 0xfe
                            && (candidate[i+2] & 255) == 0xe0
                            && (candidate[i+3] & 255) == waitingAddress
                            && (candidate[i+4] & 255) == waitingCommand) {
                        response = Arrays.copyOfRange(candidate, i + 5, candidate.length - 1);
                        lock.notifyAll();
                        break;
                    }
                }
            }
        }
    }

    private byte[] query(Sender sender, int address, int command, int subcommand) throws IOException {
        synchronized (lock) {
            waitingAddress = address;
            waitingCommand = command;
            response = null;
            byte[] request = subcommand < 0
                    ? new byte[]{(byte) 0xfe, (byte) 0xfe, (byte) address, (byte) 0xe0, (byte) command, (byte) 0xfd}
                    : new byte[]{(byte) 0xfe, (byte) 0xfe, (byte) address, (byte) 0xe0, (byte) command, (byte) subcommand, (byte) 0xfd};
            try {
                sender.send(request);
                long end = System.nanoTime() + 1_000_000_000L;
                while (response == null) {
                    long remaining = end - System.nanoTime();
                    if (remaining <= 0) throw new IOException("Radio did not report its VFO state");
                    try { lock.wait(Math.max(1, remaining / 1_000_000L)); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Transmission cancelled", e); }
                }
                return response;
            } finally { waitingCommand = -1; }
        }
    }

    private static long frequency(byte[] bytes, int offset) throws IOException {
        if (bytes.length != offset + 5) throw new IOException("Invalid radio frequency response");
        long value = 0, place = 1;
        for (int i = offset; i < bytes.length; i++) {
            int low = bytes[i] & 15, high = (bytes[i] >>> 4) & 15;
            if (low > 9 || high > 9) throw new IOException("Invalid radio frequency response");
            value += (low + high * 10L) * place;
            place *= 100;
        }
        return value;
    }

    public long verify(Sender sender, int address, long expectedHz) throws IOException {
        if (address < 0 || address > 255 || expectedHz <= 0) throw new IOException("Invalid radio configuration");
        byte[] split = query(sender, address, 0x0f, -1);
        if (split.length != 1 || (split[0] != 0 && split[0] != 1))
            throw new IOException("Radio did not report a valid split state");
        long activeHz = frequency(query(sender, address, 0x03, -1), 0);
        if (activeHz != expectedHz) throw new IOException("Radio receive dial differs from the selected FT8 frequency");
        if (split[0] == 1) {
            byte[] other = query(sender, address, 0x25, 0x01);
            // Some G90 firmware answers the background query with index 00.
            if (other.length != 6 || (other[0] != 0 && other[0] != 1))
                throw new IOException("Radio did not report the split transmit VFO");
            long otherHz = frequency(other, 1);
            // FT8 split uses a small dial offset; reject cross-band and large shifts.
            if (Math.abs(otherHz - expectedHz) > 3000)
                throw new IOException("Split transmit dial is too far from the selected FT8 frequency");
            return otherHz;
        }
        return activeHz;
    }
}
