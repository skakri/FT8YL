package radio.yl3ask.ft8yl.connector;

/**
 * Connector callbacks
 * @author BGY70Z
 * @date 2023-03-20
 */
public interface OnConnectorStateChanged {
    void onDisconnected();
    void onConnected();
    void onRunError(String message);
}
