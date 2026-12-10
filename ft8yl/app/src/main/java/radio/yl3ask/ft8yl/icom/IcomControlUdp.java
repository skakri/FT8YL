package radio.yl3ask.ft8yl.icom;
/**
 * Icom control stream.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

public class IcomControlUdp extends ControlUdp {
    private static final String TAG = "IcomControlUdp";


    public IcomControlUdp(String userName, String password, String remoteIp, int remotePort) {
        super(userName,password,remoteIp,remotePort);

        civUdp = new IcomCivUdp();
        audioUdp = new IcomAudioUdp();

        civUdp.rigIp = remoteIp;
        audioUdp.rigIp = remoteIp;
        civUdp.openStream();
        audioUdp.openStream();
    }


    /**
     * Handle the connInfo (0x90) packet from the radio. The radio sends 0x90 twice: first busy=0, then busy=1.
     * Take the macAddress and radio name from the 0x90 packet
     *
     * @param data 0x90 packet
     */
    @Override
    public void onReceiveConnInfoPacket(byte[] data) {
        rigMacAddress = IComPacketTypes.ConnInfoPacket.getMacAddress(data);
        rigIsBusy = IComPacketTypes.ConnInfoPacket.getBusy(data);
        rigName = IComPacketTypes.ConnInfoPacket.getRigName(data);

        if (!rigIsBusy) {//First 0x90 packet received, must reply with a 0x90 packet
            sendTrackedPacket(
                    IComPacketTypes.ConnInfoPacket.connInfoPacketData(data, (short) 0
                            , localId, remoteId
                            , (byte) 0x01, (byte) 0x03, innerSeq, localToken, rigToken
                            , rigName, userName
                            , IComPacketTypes.AUDIO_SAMPLE_RATE//RX 12000 sample rate
                            , IComPacketTypes.AUDIO_SAMPLE_RATE//TX 12000 sample rate
                            , civUdp.localPort, audioUdp.localPort
                            , IComPacketTypes.XIEGU_TX_BUFFER_SIZE));//0x96 is the buffer length wfView commonly uses
                            //, IComPacketTypes.TX_BUFFER_SIZE));//0xf0 is the buffer length used in earlier tests
            innerSeq++;
        }
    }

}
