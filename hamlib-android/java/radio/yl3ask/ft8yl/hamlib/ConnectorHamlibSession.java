package radio.yl3ask.ft8yl.hamlib;

import java.io.Closeable;
import java.io.IOException;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;

/** Opens Hamlib on a connected USB or Bluetooth CAT byte stream. */
public final class ConnectorHamlibSession implements Closeable {
    private final ExclusiveCatSession<HamlibRig> session;
    private ConnectorHamlibSession(ExclusiveCatSession<HamlibRig> session) { this.session = session; }

    /** May block on the radio; invoke from a worker thread. */
    public static ConnectorHamlibSession open(BaseRigConnector transport, int model,
                                               int civAddress, ExclusiveCatSession.Failure failure)
            throws IOException {
        ExclusiveCatSession<HamlibRig> session = ExclusiveCatSession.open(transport,
            (writer, errors) -> {
                PrivateSerialBridge bridge = new PrivateSerialBridge(writer::write, errors::failed);
                return new ExclusiveCatSession.Bridge() {
                    @Override public String endpoint() { return bridge.endpoint(); }
                    @Override public void start() { bridge.start(); }
                    @Override public void deliver(byte[] bytes) throws IOException { bridge.deliver(bytes); }
                    @Override public void releaseRigEnd() throws IOException { bridge.releaseHamlibEnd(); }
                    @Override public void close() throws IOException { bridge.close(); }
                };
            }, endpoint -> new HamlibRig(model, endpoint, civAddress), failure);
        return new ConnectorHamlibSession(session);
    }
    public HamlibRig rig() throws IOException { return session.rig(); }
    @Override public void close() throws IOException { session.close(); }
}
