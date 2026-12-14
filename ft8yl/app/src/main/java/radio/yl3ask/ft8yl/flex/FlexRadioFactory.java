package radio.yl3ask.ft8yl.flex;

import android.util.Log;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;

// Enum for the VITA discovery message parser
//enum VitaTokens {
//    nullToken ,
//    ipToken,
//    portToken,
//    modelToken,
//    serialToken,
//    callsignToken,
//    nameToken,
//    dpVersionToken,
//    versionToken,
//    statusToken,
//};
/**
 * RadioFactory: all radios discovered so far.
 * RadioFactory: instantiate this class to create a Radio Factory that maintains the list flexRadios of radios discovered on the network.
 *
 * Gets VITA protocol data from UDP broadcasts on port 4992 and parses the serial number to update flexRadios.
 * @author BGY70Z
 * @date 2023-03-20
 */
public class FlexRadioFactory extends radio.yl3ask.ft8yl.RadioDiscovery<FlexRadio> {
    private static final String TAG="FlexRadioFactory";
    private static final int FLEX_DISCOVERY_PORT =4992;
    private static FlexRadioFactory instance=null;
    private final RadioUdpClient broadcastClient ;
    /**
     * Get the radio list instance
     * @return radio list instance
     */
    public static synchronized FlexRadioFactory getInstance(){
        if (instance==null){
            instance= new FlexRadioFactory();
        }
        return instance;
    }



    public FlexRadioFactory() {
        broadcastClient = new RadioUdpClient(FLEX_DISCOVERY_PORT);

        broadcastClient.setOnUdpEvents(new RadioUdpClient.OnUdpEvents() {
            @Override
            public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                VITA vita = new VITA(data);
                if (vita.isAvailable//If the packet is valid and classId=0x534CFFFF, StreamId=0x800, update the radio list
                        &&vita.informationClassCode==VITA.FLEX_CLASS_ID
                        &&vita.packetClassCode==VITA.VS_Discovery
                        &&vita.streamId==VITA.FLEX_Discovery_stream_ID){
                    updateFlexRadioList(new String(vita.payload));
                }
            }
        });
        try {
            broadcastClient.setActivated(true);
        } catch (SocketException e) {
            e.printStackTrace();
            Log.e(TAG, "FlexRadioFactory: "+e.getMessage());
        }

    }


    /**
     * Find the radio serial number in the data
     * @param s data
     * @return serial number
     */
    private String getSerialNum(String s){
        String[] strings=s.split(" ");
        for (int i = 0; i <strings.length ; i++) {
            if (strings[i].toLowerCase().startsWith("serial")){
                return strings[i].substring("serial".length()+1);
            }
        }
        return "";
    }

    private synchronized void updateFlexRadioList(String s){
        String serial=getSerialNum(s);
        if (serial.equals("")){return;}
        discover(radio -> radio.isEqual(serial), () -> new FlexRadio(s), FlexRadio::updateLastSeen);
    }

    public RadioUdpClient getBroadcastClient() { return broadcastClient; }
}
