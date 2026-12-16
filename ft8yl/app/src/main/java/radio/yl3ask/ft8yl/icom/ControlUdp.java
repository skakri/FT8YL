package radio.yl3ask.ft8yl.icom;

/**
 * Base class for the control stream.
 *
 * @author BGY70Z
 * @date 2023-08-26
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.util.Log;

import java.net.DatagramPacket;
import java.util.Timer;
import java.util.TimerTask;

public class ControlUdp extends IcomUdpBase {
    private static final String TAG = "ControlUdp";
    public final String APP_NAME = "FT8YL"; // client name sent in the Icom network login

    // Depends on the sample rate: 12000/50 = 240 samples per 20 ms, 16-bit, so 480 bytes


    public Timer tokenTimer; // renews the login token

    public String userName;
    public String password;
    public String rigName = "";
    public String audioName = "";
    public byte[] rigMacAddress = new byte[6];//Provided in 0xA8 and 0x90 packets
    public String connectionMode = "";

    public boolean gotAuthOK = false;//Token authentication passed
    public boolean isAuthenticated = false;//Login succeeded
    public boolean rigIsBusy = false;

    public IcomCivUdp civUdp;
    public AudioUdp audioUdp;


    public ControlUdp(String userName, String password, String remoteIp, int remotePort) {
        udpStyle = IcomUdpStyle.ControlUdp;
        this.userName = userName;
        this.password = password;

        this.rigIp = remoteIp;
        this.rigPort = remotePort;

    }


    @Override
    public void onDataReceived(DatagramPacket packet, byte[] data) {
        // The parent class handles the common packets:
        // control packet 0x10 (CMD_I_AM_HERE, CMD_RETRANSMIT),
        // ping packet 0x15
        // variable-length packet: RETRANSMIT, type=IComPacketTypes.CMD_RETRANSMIT
        super.onDataReceived(packet, data);
        switch (data.length) {
            case IComPacketTypes.CONTROL_SIZE://0x04 and 0x01 already handled in the parent class
                if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_HERE) {
                    rigIp = packet.getAddress().getHostAddress();
                }
                //If the radio replies I'm ready, start login
                if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_READY) {
                    sendLoginPacket();//Radio is ready, request login with an 0x80 packet
                    startIdleTimer();//Start the idle-packet timer
                }
                break;
            case IComPacketTypes.TOKEN_SIZE://Handle token renewal and the like
                onReceiveTokenPacket(data);
                break;
            case IComPacketTypes.STATUS_SIZE://0x50: radio replies with its parameters: CivPort, AudioPort, etc.
                onReceiveStatusPacket(data);
                break;
            case IComPacketTypes.LOGIN_RESPONSE_SIZE://0x60: radio replies to the login request
                onReceiveLoginResponse(data);
                break;
            case IComPacketTypes.CONNINFO_SIZE://Radio replies with 0x90 twice, differing in the busy field
                onReceiveConnInfoPacket(data);
                break;
            case IComPacketTypes.CAP_CAPABILITIES_SIZE://0xA8 packet, returns the CI-V address
                byte[] audioCap = IComPacketTypes.CapCapabilitiesPacket.getRadioCapPacket(data, 0);
                if (audioCap != null) {
                    civUdp.supportTX = IComPacketTypes.RadioCapPacket.getSupportTX(audioCap);
                    civUdp.civAddress = IComPacketTypes.RadioCapPacket.getCivAddress(audioCap);
                    audioName = IComPacketTypes.RadioCapPacket.getAudioName(audioCap);
                }
                break;
        }
    }


    void openChannels(AudioUdp audio) {
        civUdp = new IcomCivUdp();
        audioUdp = audio;
        civUdp.rigIp = audioUdp.rigIp = rigIp;
        civUdp.openStream();
        audioUdp.openStream();
    }

    /**
     * Handle the connInfo (0x90) packet from the radio. The radio sends 0x90 twice: first busy=0, then busy=1.
     * Take the macAddress and radio name from the 0x90 packet
     *
     * @param data 0x90 packet
     */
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

    /**
     * Handle the radio's login reply packet
     *
     * @param data 0x60 packet
     */
    public void onReceiveLoginResponse(byte[] data) {
        if (IComPacketTypes.ControlPacket.getType(data) == 0x01) return;
        connectionMode = IComPacketTypes.LoginResponsePacket.getConnection(data);
        Log.d(TAG, "connection mode:" + connectionMode);
        if (IComPacketTypes.LoginResponsePacket.authIsOK(data)) {//errorCode=0x00, authenticated
            Log.d(TAG, "onReceiveLoginResponse: Login succeed!");
            if (!isAuthenticated) {
                rigToken = IComPacketTypes.LoginResponsePacket.getToken(data);
                Log.d(TAG, "onReceiveLoginResponse: send token confirm 0x02");
                sendTokenPacket(IComPacketTypes.TOKEN_TYPE_CONFIRM);//Send token confirm packet 0x40
                startTokenTimer();//Start the token renewal timer
                isAuthenticated = true;
            }
        }
        OnStreamEvents listener = onStreamEvents;
        if (listener != null) listener.OnLoginResponse(IComPacketTypes.LoginResponsePacket.authIsOK(data));
    }

    /**
     * Handle the radio's reply with my parameters, 0x50 packet
     *
     * @param data 0x50 packet
     */
    public void onReceiveStatusPacket(byte[] data) {
        //if (this.authDone) return;//The 6100 sends 0x50 packets frequently
        if (IComPacketTypes.ControlPacket.getType(data) == 0x01) return;
        if (IComPacketTypes.StatusPacket.getAuthOK(data)
                && IComPacketTypes.StatusPacket.getIsConnected(data)) {//Token authenticated and connected
            audioUdp.rigPort = IComPacketTypes.StatusPacket.getRigAudioPort(data);
            audioUdp.rigIp = rigIp;
            civUdp.rigPort = IComPacketTypes.StatusPacket.getRigCivPort(data);
            civUdp.rigIp = rigIp;
            Log.e(TAG, String.format("onReceiveStatusPacket: Status packet 0x50: civRigPort:%d,audioRigPort:%d"
                    , civUdp.rigPort, audioUdp.rigPort));
            //todo The 6100 differs from Icom here
            civUdp.startAreYouThereTimer();//CI-V port starts connecting to the radio
            audioUdp.startAreYouThereTimer();//Audio port starts connecting to the radio
        }//Handle closing the connection in an else???
    }

    /**
     * Handle a token packet
     *
     * @param data 0x40 packet
     */
    public void onReceiveTokenPacket(byte[] data) {
        //Check whether it is a token renewal packet
        if (IComPacketTypes.TokenPacket.getRequestType(data) == IComPacketTypes.TOKEN_TYPE_RENEWAL
                && IComPacketTypes.TokenPacket.getRequestReply(data) == 0x02
                && IComPacketTypes.ControlPacket.getType(data) != IComPacketTypes.CMD_RETRANSMIT) {
            int response = IComPacketTypes.TokenPacket.getResponse(data);
            if (response == 0x0000) {//Renewal succeeded
                gotAuthOK = true;
            } else if (response == 0xffffffff) {
                remoteId = IComPacketTypes.ControlPacket.getSentId(data);
                localToken = IComPacketTypes.TokenPacket.getTokRequest(data);
                rigToken = IComPacketTypes.TokenPacket.getToken(data);
                sendConnectionRequest();//Request connection
            } else {
                Log.e(TAG, "Token renewal failed,unknow response");
            }
        }
    }

    /**
     * Send a CI-V command
     *
     * @param data command
     */
    public void sendCivData(byte[] data) {
        civUdp.sendCivData(data);
    }

    /**
     * Send audio data to the radio
     *
     * @param data data
     */
    public void sendWaveData(float[] data, AudioDelivery delivery) {
        audioUdp.sendTxAudioData(data, delivery);
    }

    /**
     * Send an 0x90 packet to request a connection from the radio
     */
    public void sendConnectionRequest() {
        sendTrackedPacket(IComPacketTypes.ConnInfoPacket.connectRequestPacket((short) 0
                , localId, remoteId, (byte) 0x01, (byte) 0x03, innerSeq, localToken, rigToken
                , rigMacAddress, rigName, userName, IComPacketTypes.AUDIO_SAMPLE_RATE
                , civUdp.getLocalPort(), audioUdp.getLocalPort()
                , IComPacketTypes.TX_BUFFER_SIZE));
        innerSeq++;
    }

    /**
     * Send the login packet (0x80)
     */
    public void sendLoginPacket() {
        sendTrackedPacket(IComPacketTypes.LoginPacket.loginPacketData((short) 0
                , localId, remoteId, innerSeq, localToken, rigToken, userName, password, APP_NAME));
        innerSeq++;
    }

    @Override
    public void setOnStreamEvents(OnStreamEvents onStreamEvents) {
        super.setOnStreamEvents(onStreamEvents);
        audioUdp.onStreamEvents = onStreamEvents;
        civUdp.onStreamEvents = onStreamEvents;
    }

    /**
     * Start the token renewal timer
     */
    public void startTokenTimer() {
        stopTimer(tokenTimer);
        Log.d(TAG, String.format("start Toke Timer: local port:%d,remote port %d", localPort, rigPort));
        tokenTimer = new Timer();
        tokenTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                sendTokenPacket(IComPacketTypes.TOKEN_TYPE_RENEWAL);
            }
        }, IComPacketTypes.TOKEN_RENEWAL_PERIOD_MS, IComPacketTypes.TOKEN_RENEWAL_PERIOD_MS);
    }

    public void closeAll() {
        stopTimer(tokenTimer);
        sendTrackedPacket(IComPacketTypes.TokenPacket.getTokenPacketData((short) 0
                , localId, remoteId, IComPacketTypes.TOKEN_TYPE_DELETE, innerSeq, localToken, rigToken));
        innerSeq++;
        this.close();
        civUdp.close();
        audioUdp.stopTXAudio();
        audioUdp.close();

        civUdp.sendOpenClose(false);
    }
}
