package com.bg7yoz.ft8cn.digibrig;

import java.io.IOException;
import java.util.Arrays;

public class CivTransmitGuardTest {
    static byte[] frame(int command, int... data) {
        byte[] b = new byte[data.length + 6];
        b[0] = b[1] = (byte) 0xfe; b[2] = (byte) 0xe0; b[3] = 0x70; b[4] = (byte) command;
        for (int i = 0; i < data.length; i++) b[5+i] = (byte) data[i];
        b[b.length-1] = (byte) 0xfd; return b;
    }
    static void verify(int split, int otherMhz, int otherKhz, boolean success) throws Exception {
        CivTransmitGuard guard = new CivTransmitGuard();
        CivTransmitGuard.Sender sender = request -> {
            int command = request[4] & 255;
            byte[] reply;
            if (command == 0x0f) reply = frame(command, split);
            else if (command == 0x03) reply = frame(command, 0, 0x40, 0x07, 0x07, 0);
            else reply = frame(command, 0, 0, otherKhz, 0x07, otherMhz, 0);
            guard.receive(request); // Ignore adapter echo.
            guard.receive(Arrays.copyOfRange(reply, 0, 3));
            guard.receive(Arrays.copyOfRange(reply, 3, reply.length));
        };
        try { guard.verify(sender, 0x70, 7074000); if (!success) throw new AssertionError("accepted unsafe VFO"); }
        catch (IOException e) { if (success) throw e; }
    }
    public static void main(String[] args) throws Exception {
        verify(0, 0x21, 0x40, true);
        verify(1, 0x07, 0x40, true);
        verify(1, 0x07, 0x50, true);
        verify(1, 0x21, 0x40, false);
        verify(2, 0x07, 0x40, false);
        CivTransmitGuard guard = new CivTransmitGuard();
        try { guard.verify(bytes -> {}, 0x70, 7074000); throw new AssertionError("accepted missing reply"); }
        catch (IOException expected) { }
    }
}
