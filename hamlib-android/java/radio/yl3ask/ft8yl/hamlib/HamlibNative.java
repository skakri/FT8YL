package radio.yl3ask.ft8yl.hamlib;

import java.io.IOException;

/** JNI boundary for a single Hamlib rig; calls are serialized by HamlibRig. */
final class HamlibNative {
    static { System.loadLibrary("hamlib_jni"); }
    private HamlibNative() { }
    static native String[] listModels();
    static native byte[] capturePttOff(long handle) throws IOException;
    static native void setDirectPtt(long handle, boolean on) throws IOException;
    static native long openRig(int model, String endpoint, int civAddress,
                               PrivateSerialBridge.SerialWriter serialWriter) throws IOException;
    static native void close(long handle);
    static native void setUsbMode(long handle, boolean digital) throws IOException;
    static native long getFrequency(long handle) throws IOException;
    static native void setFrequency(long handle, long hz) throws IOException;
    static native long getSplitInfo(long handle, boolean retryRejected) throws IOException;
    static native String getMode(long handle, boolean split) throws IOException;
    static native String[] receiveModes(long handle);
    static native void setReceiveMode(long handle, String mode) throws IOException;
    static native String[] agcOptions(long handle);
    static native double receiveLevel(long handle, boolean gain);
    static native boolean canSetReceiveLevel(long handle, boolean gain);
    static native void setReceiveLevel(long handle, boolean gain, double value) throws IOException;
    static native long getVfo(long handle) throws IOException;
    static native long[] listVfos(long handle);
    static native String vfoName(long vfo);
    static native void selectVfo(long handle, long vfo) throws IOException;
    static native boolean directFrequency(long handle);
    /** The G90's raw 0x25/0x26 0x01: the non-selected VFO without switching to it. */
    static native boolean directOtherVfo(long handle);
    static native long otherFrequency(long handle) throws IOException;
    static native void setOtherFrequency(long handle, long hz) throws IOException;
    static native String otherMode(long handle) throws IOException;
    /** USB, PKTUSB, LSB or PKTLSB, keeping the other VFO's filter. */
    static native void setOtherMode(long handle, String mode) throws IOException;
    static native int splitCapabilities(long handle);
    static native void setSplit(long handle, boolean enabled, long txVfo) throws IOException;
    static native void enableSplit(long handle, long txVfo) throws IOException;
    static native long getSplitFrequency(long handle) throws IOException;
    static native void setSplitFrequency(long handle, long hz) throws IOException;
    static native void setSplitMode(long handle, String mode) throws IOException;
    static native void flushInput(long handle);
    static native void pttReleasedExternally(long handle);
}
