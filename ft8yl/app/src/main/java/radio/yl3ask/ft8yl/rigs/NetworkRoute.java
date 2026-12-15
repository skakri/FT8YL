package radio.yl3ask.ft8yl.rigs;

import java.util.concurrent.ScheduledExecutorService;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.icom.IComWifiRig;
import radio.yl3ask.ft8yl.icom.WifiRig;
import radio.yl3ask.ft8yl.icom.XieGuWifiRig;

/** Saved instruction IDs select a protocol, not necessarily a radio with a built-in server. */
public enum NetworkRoute {
    ICOM, LEGACY_ICOM, XIEGU, FLEX, FT8CNS, UNAVAILABLE;

    public static NetworkRoute forProfile(int mode, int instruction) {
        if (mode != ConnectMode.NETWORK) return UNAVAILABLE;
        switch (instruction) {
            case InstructionSet.ICOM: return ICOM;
            case InstructionSet.ICOM_756: return LEGACY_ICOM;
            case InstructionSet.XIEGU_6100: return XIEGU;
            case InstructionSet.FLEX_NETWORK: return FLEX;
            case InstructionSet.XIEGU_6100_FT8CNS: return FT8CNS;
            default: return UNAVAILABLE;
        }
    }

    public WifiRig login(String ip, int port, String user, String password) {
        switch (this) {
            case ICOM:
            case LEGACY_ICOM:
                return new IComWifiRig(ip, port, user, password);
            case XIEGU:
                return new XieGuWifiRig(ip, port, user, password);
            default:
                throw new IllegalStateException("No network login for " + this);
        }
    }

    public BaseRig createRig(int address, ScheduledExecutorService commands) {
        switch (this) {
            case ICOM:
            case LEGACY_ICOM: return new IcomRig(address, this == ICOM, commands);
            case XIEGU: return new XieGu6100Rig(address);
            case FLEX: return new FlexNetworkRig();
            case FT8CNS: return new XieGu6100NetRig(address);
            default: throw new IllegalStateException("No network rig for " + this);
        }
    }
}
