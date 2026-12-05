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
    static native void enableSplit(long handle, long txVfo) throws IOException;
    static native long getSplitFrequency(long handle) throws IOException;
    static native void setSplitFrequency(long handle, long hz) throws IOException;
}
