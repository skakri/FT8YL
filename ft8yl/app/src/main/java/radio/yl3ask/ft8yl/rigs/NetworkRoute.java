package radio.yl3ask.ft8yl.rigs;

import java.util.concurrent.ScheduledExecutorService;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.icom.IComWifiRig;
import radio.yl3ask.ft8yl.icom.WifiRig;
import radio.yl3ask.ft8yl.icom.XieGuWifiRig;

/** Network routes for radios that serve the network themselves. Any other radio uses Digibrig. */
public enum NetworkRoute {
    ICOM, XIEGU, FLEX, UNAVAILABLE;

    public static NetworkRoute forProfile(int mode, int instruction) {
        if (mode != ConnectMode.NETWORK) return UNAVAILABLE;
        switch (instruction) {
            case InstructionSet.ICOM: return ICOM;
            case InstructionSet.XIEGU_6100: return XIEGU;
            case InstructionSet.FLEX_NETWORK: return FLEX;
            default: return UNAVAILABLE;
        }
    }

    public WifiRig login(String ip, int port, String user, String password) {
        switch (this) {
            case ICOM:
                return new IComWifiRig(ip, port, user, password);
            case XIEGU:
                return new XieGuWifiRig(ip, port, user, password);
            default:
                throw new IllegalStateException("No network login for " + this);
        }
    }

    public BaseRig createRig(int address, ScheduledExecutorService commands) {
        switch (this) {
            case ICOM: return new IcomRig(address, commands);
            case XIEGU: return new XieGu6100Rig(address, commands);
            case FLEX: return new FlexNetworkRig();
            default: throw new IllegalStateException("No network rig for " + this);
        }
    }
}
