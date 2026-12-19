package radio.yl3ask.ft8yl.digibrig;

import java.io.IOException;

/** Low-level Digibrig transport. Blocking reads must run on worker threads. */
public final class DigibrigNative {
    static {
        System.loadLibrary("digibrig_android");
    }

    private DigibrigNative() {}

    /** Address is a numeric IP and port; certificate contains DER-encoded X.509. */
    public static native long connect(String address, byte[] certificate, String token)
            throws IOException;
    public static native byte[] spectrumRow(long handle, long dial, int width, int span,
                                            float center, boolean restore) throws IOException;
    public static native void close(long handle) throws IOException;
    public static native void setBaud(long handle, int baud) throws IOException;
    public static native boolean supportsCatPtt(long handle) throws IOException;
    /** How far ahead of air time the router accepts TX audio, in ms; 0 on older routers. */
    public static native int txLeadMillis(long handle) throws IOException;
    public static native void stageAudio(long handle, byte[] prefix) throws IOException;
    public static native void confirmPrefix(long handle) throws IOException;
    public static native void activateAudio(long handle) throws IOException;
    public static native void discardPendingAudio(long handle) throws IOException;
    /** Returns the generation of an acknowledged router release lease. */
    public static native long armCatPtt(long handle, byte[] off) throws IOException;
    /** Accepts a keying write only while its exact release lease is active. */
    public static native void sendCatPtt(long handle, long generation, byte[] bytes) throws IOException;
    public static native void stopCatPtt(long handle) throws IOException;
    public static native void sendSerial(long handle, byte[] bytes) throws IOException;
    public static native byte[] readSerial(long handle) throws IOException;
    /** Receive one datagram into the adaptive jitter buffer; blocks. */
    public static native void bufferAudio(long handle) throws IOException;
    public static native void setReceiveRate(long handle, int hz) throws IOException;
    /** Decoder samples first, followed by 4x as many 48 kHz samples if monitoring. */
    public static native float[] renderAudio(long handle, boolean monitor) throws IOException;
    /** Smoothed RTT (us), congestion window (bytes), sent packets, declared losses, congestion events. */
    public static native long[] pathStats(long handle) throws IOException;
    /** Receive playout totals: missing frames, late frames, resyncs and refill frames. */
    public static native long[] receiveStats(long handle) throws IOException;
    /** One 10 ms frame of 48 kHz mono signed 16-bit little-endian samples. */
    public static native void sendAudio(long handle, byte[] pcm) throws IOException;
}
