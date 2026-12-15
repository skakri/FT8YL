package radio.yl3ask.ft8yl;

/** Test stub: the real class loads the native decoder. */
public class Ft8DecodedMessage {
    public static int sample_rate = 12000;
    public static float[] generateFt8(Ft8Message msg, float frequency, int sampleRate, boolean ft4) {
        return new float[480];
    }
    public static int[] computeHashes(String callsign) { return new int[3]; }
}
