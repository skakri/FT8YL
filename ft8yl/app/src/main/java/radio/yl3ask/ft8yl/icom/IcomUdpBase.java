package radio.yl3ask.ft8yl.icom;

/**
 * Thin UDP stream wrapper.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Timer;
import java.util.TimerTask;


public class IcomUdpBase {
    public enum IcomUdpStyle {//Stream type
        UdpBase,
        ControlUdp,
        CivUdp,
        AudioUdp
    }

    public static String getUdpStyle(IcomUdpStyle style) {
        switch (style) {
            case ControlUdp:
                return GeneralVariables.getStringFromResource(R.string.control_stream);
            case CivUdp:
                return GeneralVariables.getStringFromResource(R.string.civ_stream);
            case AudioUdp:
                return GeneralVariables.getStringFromResource(R.string.audio_stream);
            default:
                return GeneralVariables.getStringFromResource(R.string.data_stream);
        }
    }

    /**
     * Event interface
     */
    public interface OnStreamEvents {
        void OnReceivedIAmHere(byte[] data);

        void OnReceivedCivData(byte[] data);

        void OnReceivedAudioData(byte[] audioData);

        void OnUdpSendIOException(IcomUdpStyle style, IOException e);

        void OnLoginResponse(boolean authIsOK);
        //void OnWatchDogAlert(IcomUdpStyle style,boolean isAlerted);
    }

    public IcomUdpStyle udpStyle = IcomUdpStyle.UdpBase;

    private static final String TAG = "IcomUdpBase";
    public int rigPort;
    public String rigIp;
    public int localPort;
    public int localId = (int) System.currentTimeMillis();//Random ID, seeded from the current time
    public int remoteId;
    public boolean authDone = false;//Logged in
    public boolean rigReadyDone = false;//Radio is ready: control can log in, CI-V can open.
    public short trackedSeq = 1;//are you there=0, are you ready=1; tracked packets are sent only after are you ready
    public short pingSeq = 0;//Ping starts at 0
    public short innerSeq = 0x30;
    public int rigToken;//Token provided by the radio
    public short localToken = (short) System.currentTimeMillis();//Locally generated token, can be random
    public volatile boolean isPttOn = false;


    public volatile IcomSeqBuffer txSeqBuffer = new IcomSeqBuffer();//History of sent commands
    //public IcomSeqBuffer rxSeqBuffer = new IcomSeqBuffer();//History of received commands
    public long lastReceivedTime = System.currentTimeMillis();//Time data was last received
    public long lastSentTime = System.currentTimeMillis();//Time data was last sent


    public IcomUdpClient udpClient;//UDP client for talking to the radio


    public volatile OnStreamEvents onStreamEvents;//Event handlers
    //Timer: the code to run is a TimerTask, scheduled with timer.schedule(task,delay,period)
    public Timer areYouThereTimer;
    private AreYouThereTimerTask areYouThereTask = null;
    public Timer pingTimer;
    public Timer idleTimer;//Timer for sending idle packets


    public void close() {
        onStreamEvents = null;//No need to show network error messages anymore
        sendUntrackedPacket(IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_DISCONNECT
                , (short) 0, localId, remoteId));
        stopTimer(areYouThereTimer);
        stopTimer(pingTimer);
        stopTimer(idleTimer);
        closeStream();
    }

    /**
     * Close udpClient
     */
    public void closeStream() {
        if (udpClient != null) {
            try {
                udpClient.setActivated(false);
            } catch (SocketException e) {
                e.printStackTrace();
                Log.e(TAG, "closeStream: " + e.getMessage());
            }
        }
    }

    /**
     * Open the UDP stream port. If already open it is opened again, and the local port will likely change
     */
    public void openStream() {//Open
        if (udpClient == null) {
            udpClient = new IcomUdpClient(-1);
        }
        udpClient.setOnUdpEvents(new IcomUdpClient.OnUdpEvents() {
            @Override
            public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                //Drop invalid packets
                if (data.length < IComPacketTypes.CONTROL_SIZE) return;//Bail out if shorter than the smallest control packet
                if (IComPacketTypes.ControlPacket.getRcvdId(data) != localId)
                    return;//Also bail out if the received ID differs from mine

                onDataReceived(packet, data);
            }

            @Override
            public void OnUdpSendIOException(IOException e) {
                reportSendError(e);
            }
        });

        try {
            if (udpClient.isActivated()) udpClient.setActivated(false);
            if (udpStyle == IcomUdpStyle.AudioUdp) txSeqBuffer = new IcomSeqBuffer();
            udpClient.setActivated(true);
            localPort = udpClient.getLocalPort();
            Log.d(TAG, "IcomUdpBase: Open udp local port:" + localPort);
        } catch (SocketException e) {
            throw new IllegalStateException(getUdpStyle(udpStyle) + ": " + e.getMessage(), e);
        }
    }

    /**
     * Whether UDP is open
     * @return whether
     */
    public boolean streamOpened() {
        if (udpClient == null) {
            return false;
        } else {
            return udpClient.isActivated();
        }
    }

    /**
     * Handling after data is received; subclasses may override
     *
     * @param data data
     */
    public void onDataReceived(DatagramPacket packet, byte[] data) {

        //Common packet handling here; anything specific can be overridden in subclasses.
        switch (data.length) {
            case IComPacketTypes.CONTROL_SIZE://Control packet, handles I'm here and retransmit
                onReceivedControlPacket(data);
                break;
            case IComPacketTypes.PING_SIZE://Ping packet
                onReceivedPingPacket(data);//Reply to ping
                break;
            case IComPacketTypes.RETRANSMIT_RANGE_SIZE://0x18, request retransmit of a sequence range
                break;

        }

        //Handle multiple retransmit requests at once: type=0x01, len!=0x10; the sequence numbers are a short array after byte 0x10.
        if (data.length != IComPacketTypes.CONTROL_SIZE
                && IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_RETRANSMIT) {
            retransmitMultiPacket(data);
        }

        //todo- On receive, if not a ping packet and type=0x00&&seq!=0x00 it is a command; consider adding it to rxSeqBuffer.
        //todo- The receive command buffer is rxSeqBuffer

    }

    /**
     * On receiving a Control (0x10) packet
     *
     * @param data packet
     */
    public void onReceivedControlPacket(byte[] data) {
        //todo Should implement replying to type=0x01 commands, i.e. retransmit
        switch (IComPacketTypes.ControlPacket.getType(data)) {
            case IComPacketTypes.CMD_I_AM_HERE:
                if (onStreamEvents != null) {
                    onStreamEvents.OnReceivedIAmHere(data);
                }
                remoteId = IComPacketTypes.ControlPacket.getSentId(data);//Record the peer's ID
                stopTimer(areYouThereTimer);//Stop the are you there timer
                startPingTimer();//Start the ping timer; all 3 ports ping
                //Send are you ready?
                sendUntrackedPacket(IComPacketTypes.ControlPacket.toBytes(
                        IComPacketTypes.CMD_ARE_YOU_READY, (short) 1, localId, remoteId
                ));
                //Start the idle timer in the control stream
                //If the ping timer is not running, start it at 500ms; all 3 ports ping
                break;
            case IComPacketTypes.CMD_I_AM_READY:
                //startIdleTimer();//Start the idle-packet timer
                //Each port handles this differently, implemented in subclass overrides
                //control: login
                //civ: openClose
                //audio: none seen
                break;
            case IComPacketTypes.CMD_RETRANSMIT://A packet needs retransmitting
                retransmitPacket(data);
                break;
        }

    }

    /**
     * Find and retransmit a single packet
     *
     * @param data request packet from the radio
     */
    public void retransmitPacket(byte[] data) {
        retransmitPacket(IComPacketTypes.ControlPacket.getSeq(data));
    }

    /**
     * Find and retransmit a single packet
     *
     * @param retransmitSeq sequence number to retransmit
     */
    public synchronized void retransmitPacket(short retransmitSeq) {
        byte[] packet = txSeqBuffer.get(retransmitSeq);

        if (packet != null) {//Found the previously sent packet
            sendUntrackedPacket(packet);
        } else {//Packet not found, send an empty packet
            sendUntrackedPacket(IComPacketTypes.ControlPacket.idlePacketData(retransmitSeq, localId, remoteId));
        }
    }

    /**
     * Find and retransmit multiple packets; format is controlPacket + short array
     *
     * @param data request packet from the radio
     */
    public void retransmitMultiPacket(byte[] data) {
        if (data.length <= IComPacketTypes.CONTROL_SIZE) return;
        if (IComPacketTypes.ControlPacket.getType(data) != IComPacketTypes.CMD_RETRANSMIT) return;
        for (int i = 0x10; i < data.length; i = i + 2) {
            if (i + 1 > data.length - 1) break;//Guard against index overflow if the byte count is odd
            //Retransmit the command
            retransmitPacket(IComPacketTypes.readShortBigEndianData(data, i));
        }
    }


    /**
     * Start the Are you there timer
     * Fires every 500ms
     * The Are you there packet is a control packet 0x10, type 0x03
     */
    public void startAreYouThereTimer() {
        Log.e(TAG, "startAreYouThereTimer: stop timer:" + this.toString());
        stopTimer(areYouThereTimer);

        areYouThereTimer = new Timer();

        areYouThereTimer.scheduleAtFixedRate(new AreYouThereTimerTask()
                , 0, IComPacketTypes.ARE_YOU_THERE_PERIOD_MS);
    }

    /**
     * Start the ping timer
     */
    public void startPingTimer() {
        stopTimer(pingTimer);//Stop any previously running timer
        Log.d(TAG, String.format("start PingTimer: local port:%d,remote port %d", localPort, rigPort));
        pingTimer = new Timer();
        pingTimer.scheduleAtFixedRate(new PingTimerTask(), 0, IComPacketTypes.PING_PERIOD_MS);
    }

    /**
     * Idle-packet timer
     */
    public void startIdleTimer() {
        stopTimer(idleTimer);
        Log.d(TAG, String.format("start Idle Timer: local port:%d,remote port %d", localPort, rigPort));
        idleTimer = new Timer();
        idleTimer.scheduleAtFixedRate(new IdleTimerTask(), IComPacketTypes.IDLE_PERIOD_MS
                , IComPacketTypes.IDLE_PERIOD_MS);
    }

    /**
     * Stop a timer
     *
     * @param timer timer
     */
    public void stopTimer(Timer timer) {
        if (timer != null) {
            timer.cancel();
            timer.purge();
            timer = null;
        }
    }


    public void onReceivedPingPacket(byte[] data) {
        //Two cases: the radio pings me, or the radio replies to my ping
        if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_PING) {
            if (IComPacketTypes.PingPacket.getReply(data) == 0x00) {//Radio is pinging me
                sendReplyPingPacket(data);//Reply to the radio's ping
            } else {//Reply to my ping, increment the sequence
                if (IComPacketTypes.ControlPacket.getSeq(data) == pingSeq) {
                    pingSeq++;
                }
            }
        }
    }

    /**
     * Send a token packet (0x40)
     * @param requestType token type: 0x02 confirm, 0x05 renew
     */
    public void sendTokenPacket(byte requestType) {
        sendTrackedPacket(IComPacketTypes.TokenPacket.getTokenPacketData((short) 0
                , localId, remoteId, requestType, innerSeq, localToken, rigToken));
        innerSeq++;
    }

    /**
     * Send a ping packet to the radio
     */
    public void sendPingPacket() {
        byte[] data = IComPacketTypes.PingPacket.sendPingData(localId, remoteId, pingSeq);
        sendUntrackedPacket(data);//Ping has its own sequence, so send it untracked
        //pingSeq++; increment only after the radio replies
    }

    /**
     * Reply to the radio's ping
     *
     * @param data the peer's ping data
     */
    public void sendReplyPingPacket(byte[] data) {
        byte[] packet = IComPacketTypes.PingPacket.sendReplayPingData(data, localId, remoteId);
        sendUntrackedPacket(packet);
    }

    /**
     * Send a command packet
     *
     * @param data packet
     */
    public synchronized void sendUntrackedPacket(byte[] data) {
        if (udpClient == null) return; // Closing a partially opened connection.
        try {
            if (udpStyle == IcomUdpStyle.AudioUdp && IComPacketTypes.AudioPacket.isAudioPacket(data))
                udpClient.sendData(data, rigIp, rigPort, null); // Retries use audio capacity and never count twice.
            else udpClient.sendData(data, rigIp, rigPort);
        } catch (UnknownHostException e) {
            reportSendError(e);
        }
    }

    /**
     * Send a tracked packet
     *
     * @param data packet
     */
    public synchronized void sendTrackedPacket(byte[] data) {
        sendTrackedPacket(data, false, null);
    }

    protected synchronized void sendTrackedPacket(byte[] data, AudioDelivery delivery) {
        sendTrackedPacket(data, true, delivery);
    }

    private void sendTrackedPacket(byte[] data, boolean audio, AudioDelivery delivery) {
        if (udpClient == null) return;
        try {
            lastSentTime = System.currentTimeMillis();
            System.arraycopy(IComPacketTypes.shortToBigEndian(trackedSeq), 0
                    , data, 6, 2);//Write the sequence number into the data
            if (audio) udpClient.sendData(data, rigIp, rigPort, delivery);
            else udpClient.sendData(data, rigIp, rigPort);
            txSeqBuffer.add(trackedSeq, data);
            trackedSeq++;
        } catch (UnknownHostException e) {
            reportSendError(e);
        }
    }

    private void reportSendError(IOException error) {
        OnStreamEvents listener = onStreamEvents;
        if (listener != null) listener.OnUdpSendIOException(udpStyle, error);
    }

    public int getLocalPort() {
        return localPort;
    }

    /**
     * Send an empty packet, tracked. Usually called from idleTimer; kept here for convenience.
     */
    public void sendIdlePacket() {
        //seq is set to 0 because sendTrackedPacket writes trackedSeq into the packet
        sendTrackedPacket(IComPacketTypes.ControlPacket.idlePacketData((short) 0, localPort, remoteId));
    }


    public OnStreamEvents getOnStreamEvents() {
        return onStreamEvents;
    }

    public void setOnStreamEvents(OnStreamEvents onStreamEvents) {
        this.onStreamEvents = onStreamEvents;
    }

    /**
     * Are you there timer task
     * Control packet 0x10, type 0x03
     */
    public class AreYouThereTimerTask extends TimerTask {
        @Override
        public void run() {
            Log.d(TAG, String.format("Task,AreYouThereTimer: local port:%d,remote port %d", localPort, rigPort));
            sendUntrackedPacket(
                    IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_ARE_YOU_THERE
                            , (short) 0, localId, 0));
        }
    }

    /**
     * Ping timer task
     */
    public class PingTimerTask extends TimerTask {
        @Override
        public void run() {
            sendPingPacket();//Send ping packet
        }
    }

    /**
     * Idle command timer task
     */
    public class IdleTimerTask extends TimerTask {

        @Override
        public void run() {
            if (txSeqBuffer.getTimeOut() > 200) {//If no command was sent for over 200 ms, send an empty one
                sendTrackedPacket(
                        IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_NULL
                                , (short) 0, localId, remoteId));
            }
        }
    }

}
