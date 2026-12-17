package radio.yl3ask.ft8yl.hamlib;

import java.io.IOException;

/** Test stub: a simplex radio on one address. Counts CAT reads and can fail them. */
final class HamlibNative {
    static long hz = 7074000;
    static String mode = "PKTUSB";
    static boolean fail;
    /** Split with TX on VFO B, as the G90 is used. */
    static boolean split;
    static int reads;

    private static void read() throws IOException {
        reads++;
        if (fail) throw new IOException("No CAT reply");
    }

    static String[] listModels() { return new String[0]; }
    static byte[] capturePttOff(long h) throws IOException { return new byte[0]; }
    static void setDirectPtt(long h, boolean on) throws IOException { }
    static void pttReleasedExternally(long h) { }
    static long openRig(int m, String e, int c, PrivateSerialBridge.SerialWriter w) throws IOException { return 1; }
    static void close(long h) { }
    static void setUsbMode(long h, boolean digital) throws IOException { }
    static long getFrequency(long h) throws IOException { read(); return hz; }
    static void setFrequency(long h, long f) throws IOException { hz = f; }
    static long getSplitInfo(long h, boolean retry) throws IOException { read(); return split ? (2L << 1) | 1 : 0; }
    static String getMode(long h, boolean split) throws IOException { read(); return mode; }
    static String[] receiveModes(long h) { return new String[]{"USB", "PKTUSB"}; }
    static void setReceiveMode(long h, String m) throws IOException { mode = m; }
    static String[] agcOptions(long h) { return new String[0]; }
    static double receiveLevel(long h, boolean gain) { return 0; }
    static boolean canSetReceiveLevel(long h, boolean gain) { return false; }
    static void setReceiveLevel(long h, boolean gain, double v) throws IOException { }
    static long getVfo(long h) throws IOException { return 1; }
    static long[] listVfos(long h) { return new long[]{1, 2}; }
    static String vfoName(long v) { return "VFO"; }
    static void selectVfo(long h, long v) throws IOException { }
    static boolean directFrequency(long h) { return true; }
    static boolean directOtherVfo(long h) { return false; }
    static long otherFrequency(long h) throws IOException { read(); return hz + 1000; }
    static void setOtherFrequency(long h, long f) throws IOException { }
    static String otherMode(long h) throws IOException { read(); return mode; }
    static void setOtherMode(long h, String m) throws IOException { }
    static void setSplitMode(long h, String m) throws IOException { }
    static int splitCapabilities(long h) { return 3; }
    static void setSplit(long h, boolean on, long tx) throws IOException { }
    static void enableSplit(long h, long tx) throws IOException { }
    static void flushInput(long h) { }
    static long getSplitFrequency(long h) throws IOException { read(); return hz + 1000; }
    static void setSplitFrequency(long h, long f) throws IOException { }
}
