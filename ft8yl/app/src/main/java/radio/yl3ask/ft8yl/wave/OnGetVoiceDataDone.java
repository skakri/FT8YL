package radio.yl3ask.ft8yl.wave;

/**
 * Callback for obtained audio
 * @author BGY70Z
 * @date 2023-03-20
 */
public interface OnGetVoiceDataDone {
    void onGetDone(float[] data);

    /** Samples still to come from this same recorder delivery. */
    default void onGetDone(float[] data, int remainingSamples) {
        onGetDone(data);
    }
}
