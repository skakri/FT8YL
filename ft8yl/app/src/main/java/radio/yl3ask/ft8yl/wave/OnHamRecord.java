package radio.yl3ask.ft8yl.wave;

/**
 * Callback for received audio.
 * @author BGY70Z
 * @date 2023-03-20
 */
public interface OnHamRecord {
    void OnReceiveData(float[] data,int size);
}
