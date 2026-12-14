package radio.yl3ask.ft8yl.rigs;

import java.util.Arrays;

/** CI-V framing and dispatch shared by serial and Wi-Fi rigs. */
public abstract class CivRig extends BaseRig {
    protected static final int ctrAddress = 0xe0;
    private static final byte HEADER = (byte) 0xfe, END = (byte) 0xfd;
    private final byte[] frame = new byte[1024];
    private int used;

    protected boolean acceptsSource(int address) { return address == getCivAddress(); }
    protected boolean acceptsFrequency(long hz) { return hz > 0; }
    protected abstract void meter(int type, byte[] payload);
    protected void traceFrame(byte[] frame) { }

    @Override public final synchronized void onReceiveData(byte[] data) {
        for (byte b : data) {
            if (used == frame.length) used = 0;
            if (used < 2 && b != HEADER) {
                used = 0;
                continue;
            }
            if (b == HEADER && used >= 2 && frame[used - 1] == HEADER) {
                used = 2;
                continue;
            }
            frame[used++] = b;
            if (b != END) continue;
            int length = used;
            used = 0;
            if (length < 6) continue;
            traceFrame(Arrays.copyOf(frame, length));
            if ((frame[2] != (byte) ctrAddress && frame[2] != 0) || !acceptsSource(frame[3] & 255)) continue;
            switch (frame[4]) {
                case IcomRigConstant.CMD_SEND_FREQUENCY_DATA:
                case IcomRigConstant.CMD_READ_OPERATING_FREQUENCY:
                    if (length < 11) break;
                    long hz = frequency();
                    if (hz > 0 && acceptsFrequency(hz)) setFreq(hz);
                    break;
                case IcomRigConstant.CMD_READ_METER:
                    if (length >= 9) meter(frame[5] & 255, Arrays.copyOfRange(frame, 6, length - 1));
                    break;
            }
        }
    }

    private long frequency() {
        long hz = 0;
        for (int i = 9; i >= 5; i--) {
            int high = (frame[i] & 255) >> 4, low = frame[i] & 15;
            if (high > 9 || low > 9) return -1;
            hz = hz * 100 + high * 10 + low;
        }
        return hz;
    }
}
