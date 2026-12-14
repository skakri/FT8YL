package radio.yl3ask.ft8yl.x6100;

/**
 * XieguRadioFactory: all radios discovered so far.
 * RadioFactory: instantiate this class to create a Radio Factory that discovers Xiegu radios on the same LAN.
 *
 * Gets VITA protocol data from UDP broadcasts on port 7001 and parses the radio info.
 *
 * @author BGY70Z
 * @date 2023-11-29
 */


import android.util.Log;

import radio.yl3ask.ft8yl.flex.RadioUdpClient;
import radio.yl3ask.ft8yl.flex.VITA;


import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;




public class XieguRadioFactory extends radio.yl3ask.ft8yl.RadioDiscovery<X6100Radio> {
    private static final String TAG="XieguRadioFactory";
    private static final int XIEGU_DISCOVERY_PORT =7001;
    private static XieguRadioFactory instance=null;
    private final RadioUdpClient broadcastClient ;
    /**
     * Get the radio list instance
     * @return radio list instance
     */
    public static synchronized XieguRadioFactory getInstance(){
        if (instance==null){
            instance= new XieguRadioFactory();
        }
        return instance;
    }



    public XieguRadioFactory() {
        broadcastClient = new RadioUdpClient(XIEGU_DISCOVERY_PORT);


        broadcastClient.setOnUdpEvents(new RadioUdpClient.OnUdpEvents() {
            @Override
            public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                VITA vita = new VITA(data);

                if (vita.isAvailable//If the packet is valid
                        &&vita.classId64 == VITA.XIEGU_Discovery_Class_Id
                        &&vita.streamId==VITA.XIEGU_Discovery_Stream_Id){
                    InetAddress address = packet.getAddress();//Get IP address
                    updateXieguRadioList(new String(vita.payload),address.getHostAddress());
                }
            }
        });
        try {
            broadcastClient.setActivated(true);
        } catch (SocketException e) {
            e.printStackTrace();
            Log.e(TAG, "XieguRadioFactory: "+e.getMessage());
        }

    }


    /**
     * Find the radio MAC address in the data
     * @param s data
     * @return MAC address
     */
    private String getMacAddress(String s){
        String[] strings=s.split(" ");
        for (int i = 0; i <strings.length ; i++) {
            if (strings[i].toLowerCase().startsWith("mac")){
                return strings[i].substring("mac".length()+1);
            }
        }
        return "";
    }

    private synchronized void updateXieguRadioList(String s,String ip){
       String mac =  getMacAddress(s);
       if (mac.equals("")) {return;}
        discover(radio -> radio.isEqual(mac), () -> new X6100Radio(s,ip), X6100Radio::updateLastSeen);
    }

    public RadioUdpClient getBroadcastClient() { return broadcastClient; }
}
