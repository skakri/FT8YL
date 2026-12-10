package radio.yl3ask.ft8yl.rigs;

/**
 * Callback for data received from the radio
 * @author BGY70Z
 * @date 2023-03-20
 */
public interface OnConnectReceiveData {
    void onData(byte[] data);
}
