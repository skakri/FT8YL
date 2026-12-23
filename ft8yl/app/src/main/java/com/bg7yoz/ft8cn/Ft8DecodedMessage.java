package com.bg7yoz.ft8cn;

import java.nio.ByteBuffer;
import radio.yl3ask.ft8yl.Ft8Message;

/** ABI bridge for the bundled decoder, whose JNI symbols and class lookup are fixed. */
public final class Ft8DecodedMessage extends radio.yl3ask.ft8yl.Ft8DecodedMessage {
    public Ft8DecodedMessage() { super("", "", "", "", 0, 0, 0, false); }
    public Ft8DecodedMessage(String from, String to, String grid, String report,
                             float frequency, int snr, float time, boolean myCall) {
        super(from, to, grid, report, frequency, snr, time, myCall);
    }
    /**
     * Decode one slot. An [early] decode, of the slot's start, is kept for the same [slot]'s final
     * decode, which measures and subtracts those messages instead of searching for them again.
     */
    public static native Ft8DecodedMessage[] decodeFromVoice(ByteBuffer voice, int max, int mode, boolean ft4,
                                                             long slot, boolean early);
    public static native float[] generateFt8(Ft8Message msg, float frequency, int sampleRate, boolean ft4);
    public static native int packFreeTextTo77(String text, byte[] output);
    public static native int[] computeHashes(String callsign);
    public static native void saveCallsign(String callsign);
    public static native float getFFTDataInt(float[] data, int[] fft, float previousNoise, boolean autoFloor);
}
