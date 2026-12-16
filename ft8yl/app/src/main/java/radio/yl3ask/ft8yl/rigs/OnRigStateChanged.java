package radio.yl3ask.ft8yl.rigs;

/**
 * Radio state callbacks.
 * @author BGY70Z
 * @date 2023-03-20
 */
public interface OnRigStateChanged {
    void onDisconnected();
    void onConnected();
    void onPttChanged(boolean isOn);
    void onFreqChanged(long freq);
    void onRunError(String message);
    /** A meter threshold was crossed while the link is still healthy. */
    default void onMeterWarning(int messageId) { }
}
