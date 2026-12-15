package radio.yl3ask.ft8yl.log;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

/** FT8YL's PSK Reporter IPFIX packet format. See https://pskreporter.info/pskdev.html */
final class PSKReporter {
    private static final int RECEIVER = 0x9992, SENDER = 0x9993;
    private static final int VARIABLE = 0xffff;
    private final ByteBuffer packet = ByteBuffer.allocate(512);
    private final int senderStart;
    private final String call, locator, antenna, software;
    private int sequence = 1;

    PSKReporter(String call, String locator, String antenna, String software) {
        this.call = call;
        this.locator = locator;
        this.antenna = antenna;
        this.software = software;
        packet.putShort((short) 10).putShort((short) 0).putInt(0).putInt(0).putInt(new Random().nextInt());

        // Receiver template, followed by the sender template.
        int start = beginSet(3);
        packet.putShort((short) RECEIVER).putShort((short) (antenna.isEmpty() ? 3 : 4)).putShort((short) 1);
        field(2, VARIABLE); // receiver callsign
        field(4, VARIABLE); // locator
        field(8, VARIABLE); // software
        if (!antenna.isEmpty()) field(9, VARIABLE);
        endSet(start);

        start = beginSet(2);
        packet.putShort((short) SENDER).putShort((short) 8);
        field(1, VARIABLE); // sender callsign
        field(5, 4); // frequency
        field(6, 1); // SNR
        field(7, 1); // IMD
        field(10, VARIABLE); // mode
        field(11, 1); // information source
        field(3, VARIABLE); // locator
        packet.putShort((short) 150).putShort((short) 4); // flowStartSeconds
        endSet(start);

        start = beginSet(RECEIVER);
        text(call);
        text(locator);
        text(software);
        if (!antenna.isEmpty()) text(antenna);
        endSet(start);
        senderStart = beginSet(SENDER);
    }

    boolean matches(String call, String locator, String antenna, String software) {
        return this.call.equals(call) && this.locator.equals(locator)
                && this.antenna.equals(antenna) && this.software.equals(software);
    }

    private int beginSet(int id) {
        int start = packet.position();
        packet.putShort((short) id).putShort((short) 0);
        return start;
    }

    private void endSet(int start) {
        while (packet.position() % 4 != 0) packet.put((byte) 0);
        packet.putShort(start + 2, (short) (packet.position() - start));
    }

    private void field(int id, int length) {
        packet.putShort((short) (0x8000 | id)).putShort((short) length).putInt(0x768f);
    }

    private void text(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length >= 255) throw new IllegalArgumentException("PSK field too long");
        packet.put((byte) bytes.length).put(bytes);
    }

    /** Roll back an incomplete record so a bad spot cannot corrupt its neighbors. */
    boolean append(String sender, int snr, int hz, long seconds, String mode, String grid) {
        int start = packet.position();
        try {
            text(sender);
            packet.putInt(hz).put((byte) snr).put((byte) 0);
            text(mode);
            packet.put((byte) 1);
            text(grid);
            packet.putInt((int) seconds);
            return true;
        } catch (java.nio.BufferOverflowException full) {
            packet.position(start);
            if (isEmpty()) throw full;
            return false;
        } catch (RuntimeException malformed) {
            packet.position(start);
            throw malformed;
        }
    }

    boolean isEmpty() { return packet.position() == senderStart + 4; }

    byte[] finish() {
        endSet(senderStart);
        packet.putShort(2, (short) packet.position());
        packet.putInt(4, (int) (System.currentTimeMillis() / 1000));
        packet.putInt(8, sequence++);
        byte[] data = Arrays.copyOf(packet.array(), packet.position());
        packet.position(senderStart + 4);
        return data;
    }
}
