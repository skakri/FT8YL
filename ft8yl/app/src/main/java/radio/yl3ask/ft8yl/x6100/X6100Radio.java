package radio.yl3ask.ft8yl.x6100;

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import static radio.yl3ask.ft8yl.flex.VITA.XIEGU_METER_CLASS_ID;
import static radio.yl3ask.ft8yl.flex.VITA.XIEGU_METER_Stream_Id;
import static radio.yl3ask.ft8yl.flex.VITA.XIEGU_PING_CLASS_ID;
import static radio.yl3ask.ft8yl.flex.VITA.XIEGU_PING_Stream_Id;
import static radio.yl3ask.ft8yl.x6100.X6100Radio.XieguResponseStyle.RESPONSE;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import androidx.lifecycle.MutableLiveData;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.flex.RadioTcpClient;
import radio.yl3ask.ft8yl.flex.RadioUdpClient;
import radio.yl3ask.ft8yl.flex.VITA;
import radio.yl3ask.ft8yl.flex.VitaPacketType;
import radio.yl3ask.ft8yl.flex.VitaTSF;
import radio.yl3ask.ft8yl.flex.VitaTSI;
import radio.yl3ask.ft8yl.rigs.BaseRig;
import radio.yl3ask.ft8yl.rigs.IcomRigConstant;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Timer;
import java.util.TimerTask;

public class X6100Radio {
    public enum XieguCommand {
        UNKNOW,//Unknown command
        AUDIO,//Audio command
        STREAM,//Data stream command
        SUB,//Subscribe to meters
        UNSUB,//Unsubscribe from meters
        A91,//FT8 symbols
        ATU,//Auto tuner
        TUNE,//Set frequency
        MODE,//Operating mode
        PTT,//PTT operation
        SET//Set operation
    }

    public enum XieguResponseStyle {
        STATUS,//Status info, S+HANDLE
        RESPONSE,//Command response, R+client command sequence number
        HANDLE,//Handle assigned by the radio, H+handle (32-bit hex)
        VERSION,//Version, V+version
        COMMAND,//Send command, C+sequence number|command
        UNKNOW//Unknown reply type
    }

    private static final String TAG = "X6100Radio";
    private static int lossCount = 0;
    private static int currentCount = -1;

    private String modelName;//Radio model
    private String version;//Radio version
    private String rig_ip;//Radio IP
    private String mac;//MAC address
    public boolean isPttOn = false;
    /** The app's own PTT request. isPttOn also follows radio status messages, which can be stale. */
    public volatile boolean pttRequested = false;
    private int control_port = 7002;//Radio control port
    private int stream_port = 7003;//Radio stream data port
    private int discovery_port = 7001;//Discovery protocol port
    private long lastSeen;//Time of the last message
    private boolean isAvailable = true;//Whether the radio is available
    private final StringBuilder buffer = new StringBuilder();//Command buffer
    private final RadioTcpClient tcpClient = new RadioTcpClient();
    private RadioUdpClient streamClient;
    private int commandSeq = 1;//Command sequence
    private XieguCommand xieguCommand;
    private int handle = 0;
    private String commandStr;
    private int frames = 768;//Frames per period
    private int period = 64;//Period length, ms


    //************************Event listeners*******************************
    private OnReceiveDataListener onReceiveDataListener;//Data received event
    private OnTcpConnectStatus onTcpConnectStatus;//TCP connection state change event
    private OnReceiveStreamData onReceiveStreamData;//Stream data received event
    private OnCommandListener onCommandListener;//Command event
    private OnStatusListener onStatusListener;//Status event
    //*****************************************************************
    private AudioTrack audioTrack = null;


    ///******************For meter display*************
    public MutableLiveData<Long> mutablePing = new MutableLiveData<>();//Ping value
    public MutableLiveData<Integer> mutableLossPackets = new MutableLiveData<>();//Lost packet count
    public MutableLiveData<X6100Meters> mutableMeters = new MutableLiveData<>();
    private X6100Meters meters = new X6100Meters();

    private boolean swrAlert = false;
    private boolean alcAlert = false;




    private Timer pingTimer = new Timer();

    private TimerTask pingTask() {
        return new TimerTask() {
            @Override
            public void run() {

                try {
                    if (!streamClient.isActivated() || !isConnect()) {
                        pingTimer.cancel();
                        pingTimer.purge();
                        pingTimer = null;
                        return;
                    }
                    VITA vita = new VITA(VitaPacketType.EXT_DATA_WITH_STREAM
                            , VitaTSI.TSI_OTHER
                            , VitaTSF.TSF_REALTIME
                            , 0
                            , XIEGU_PING_Stream_Id
                            , XIEGU_PING_CLASS_ID);

                    vita.packetCount = 0;
                    vita.packetSize = 7;
                    vita.integerTimestamp = 0;//0 = outgoing packet, 1 = reply packet
                    vita.fracTimeStamp = System.currentTimeMillis();
                    streamClient.sendData(vita.pingDataToVita(), rig_ip, stream_port);

                } catch (Exception e) {
                    Log.e(TAG, "ping timer error:" + e.getMessage());
                }
            }
        };
    }

    /**
     * Update the last-seen time
     */
    public void updateLastSeen() {
        this.lastSeen = System.currentTimeMillis();
    }

    public X6100Radio() {
        updateLastSeen();
    }

    public X6100Radio(String s, String ip) {
        mutableLossPackets.postValue(0);
        update(s, ip);
    }

    public void update(String discoverStr, String ip) {
        Log.d(TAG, discoverStr);
        rig_ip = ip;

        String[] paras = discoverStr.replace("\0", " ").split(" ");
        version = getParameterStr(paras, "ft8cn_server_version");
        modelName = getParameterStr(paras, "model");
        mac = getParameterStr(paras, "mac");
        control_port = getParameterInt(paras, "control_port");
        stream_port = getParameterInt(paras, "stream_port");
        discovery_port = getParameterInt(paras, "discovery_port");

        updateLastSeen();
    }

    /**
     * Find a string parameter in the parameter list
     *
     * @param parameters parameter list
     * @param prefix     parameter name prefix
     * @return parameter
     */
    private String getParameterStr(String[] parameters, String prefix) {
        for (int i = 0; i < parameters.length; i++) {
            if (parameters[i].toLowerCase().startsWith(prefix.toLowerCase() + "=")) {
                return parameters[i].substring(prefix.length() + 1);
            }
        }
        //If not found, return an empty string
        return "";
    }

    /**
     * Find an int parameter in the parameter list
     *
     * @param parameters parameter list
     * @param prefix     parameter name prefix
     * @return parameter
     */
    private int getParameterInt(String[] parameters, String prefix) {
        for (int i = 0; i < parameters.length; i++) {
            if (parameters[i].toLowerCase().startsWith(prefix.toLowerCase() + "=")) {
                try {
                    return Integer.parseInt(parameters[i].substring(prefix.length() + 1));
                } catch (NumberFormatException e) {
                    e.printStackTrace();
                    Log.e(TAG, "getParameterInt exception: " + e.getMessage());
                    return 0;
                }
            }
        }
        //If not found, return 0
        return 0;

    }

    /**
     * Check whether the radio has *just* gone offline: no broadcast packet received for 5 seconds
     *
     * @return whether
     */
    public boolean isInvalidNow() {
        if (isAvailable) {//If marked online but no packet for more than 5 s, treat as just gone offline.
            isAvailable = System.currentTimeMillis() - lastSeen < 1000 * 5;//Under 5 s counts as online
            return !isAvailable;
        } else {//Already marked offline, so it did not just go offline.
            return false;
        }
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getVersion() {
        return version;
    }

    public String getRig_ip() {
        return rig_ip;
    }

    public void setRig_ip(String rig_ip) {
        this.rig_ip = rig_ip;
    }

    public String getMac() {
        return mac;
    }

    public boolean isEqual(String madAddress) {
        return this.mac.equalsIgnoreCase(madAddress);
    }

    /**
     * Connect to the radio for control
     */
    public void connect() {
        this.connect(this.rig_ip, this.control_port);
    }

    /**
     * Connect control to the radio over TCP
     *
     * @param ip   address
     * @param port port
     */
    public void connect(String ip, int port) {
        if (tcpClient.isConnect()) {
            tcpClient.disconnect();
        }
        //TCP connection events
        tcpClient.setOnDataReceiveListener(new RadioTcpClient.OnDataReceiveListener() {
            @Override
            public void onConnectSuccess() {
                if (onTcpConnectStatus != null) {
                    onTcpConnectStatus.onConnectSuccess(tcpClient);
                }
            }

            @Override
            public void onConnectFail() {
                if (onTcpConnectStatus != null) {
                    onTcpConnectStatus.onConnectFail(tcpClient);
                }
            }

            @Override
            public void onDataReceive(byte[] buffer) {
                if (onReceiveDataListener != null) {//Pass the data to XieGu6100NetRig here
                    onReceiveDataListener.onDataReceive(buffer);
                }
                onReceiveData(buffer);
            }

            @Override
            public void onConnectionClosed() {
                tcpClient.disconnect();
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.tcp_connect_closed));
                if (onTcpConnectStatus != null) {
                    onTcpConnectStatus.onConnectionClosed(tcpClient);
                }
            }
        });
        clearBufferData();//Clear buffered command data
        tcpClient.connect(ip, port);//Connect TCP

    }

    /**
     * Close the stream receive port
     */
    public synchronized void closeStreamPort() {
        if (streamClient != null) {
            if (streamClient.isActivated()) {
                try {
                    streamClient.setActivated(false);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
        streamClient = null;
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandAtuOn() {
        sendCommand(XieguCommand.ATU, "atu on");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandAtuOff() {
        sendCommand(XieguCommand.ATU, "atu off");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandAtuStart() {
        sendCommand(XieguCommand.ATU, "atu start");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandOpenStream() {
        sendCommand(XieguCommand.STREAM, String.format("stream on %d", stream_port));
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSendA91(byte[] a91, float vol, float freq) {
        sendCommand(XieguCommand.A91, String.format("a91 %.2f %.0f %s", vol, freq, BaseRig.byteToStr(a91)));
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandGetAudioInfo() {
        sendCommand(XieguCommand.AUDIO, "audio get all");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandGetStreamInfo() {
        sendCommand(XieguCommand.STREAM, "stream get");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSubAllMeter() {
        sendCommand(XieguCommand.SUB, "sub all");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSubGetMeter() {
        sendCommand(XieguCommand.SUB, "sub get");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandUnubMeter() {
        sendCommand(XieguCommand.UNSUB, "unsub");
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandTuneFreq(long freq) {
        sendCommand(XieguCommand.TUNE, String.format("tune %d", freq));
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSetMode(String mode, int filter) {
        sendCommand(XieguCommand.TUNE, String.format("mode %s %d", mode, filter));
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSetTxPower(int power) {
        sendCommand(XieguCommand.SET, String.format("set tx %d", power));
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSetTxVol(int volume) {
        sendCommand(XieguCommand.SET, String.format("set tx_vol %d", volume));
    }

    private void showAlert() {
        Log.e(TAG, String.format("ALC:%f", meters.alc));
        if (GeneralVariables.enableswrAlcAlert && (meters.swr >= 3) ) {
            if (!swrAlert) {
                swrAlert = true;
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.swr_high_alert));
            }
        } else {
            swrAlert = false;
        }


        if (GeneralVariables.enableswrAlcAlert && (meters.alc > IcomRigConstant.xiegu_alc_alert_max
                || meters.alc < IcomRigConstant.xiegu_alc_alert_min)
                ) {
            if (!alcAlert) {
                alcAlert = true;
                if (meters.alc > IcomRigConstant.xiegu_alc_alert_max) {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.alc_high_alert));
                } else {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.alc_low_alert));
                }
            }
        } else {
            alcAlert = false;
        }
    }

    /**
     * Open the stream receive port
     */
    public void openStreamPort() {
        if (streamClient != null) {
            if (streamClient.isActivated()) {
                try {
                    streamClient.setActivated(false);
                } catch (Exception e) {
                    ToastMessage.show(e.getMessage());
                    e.printStackTrace();
                }

            }
        }


        RadioUdpClient.OnUdpEvents onUdpEvents = new RadioUdpClient.OnUdpEvents() {
            @SuppressLint("DefaultLocale")
            @Override
            public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                VITA vita = new VITA(data);
                if (vita.classId64 == VITA.XIEGU_AUDIO_CLASS_ID) {//Audio data

                    //Check for packet loss
                    int temp = lossCount;
                    if (currentCount <= -1) {//Initialize the packet counter
                        currentCount = vita.packetCount;
                    }
                    if (currentCount > vita.packetCount) {//More than 16 packets lost
                        lossCount = lossCount + vita.packetCount + 16 - currentCount - 1;
                    } else if (currentCount < vita.packetCount) {//Fewer than 16 packets lost
                        lossCount = lossCount + vita.packetCount - currentCount - 1;
                    }

                    currentCount = vita.packetCount;//Reset the packet counter
                    if (lossCount > temp) {
                        Log.e(TAG, String.format("Lost packets: %d", lossCount));
                        for (int i = 0; i < (lossCount - temp); i++) {
                            Log.d(TAG, String.format("Resent data,%d,size:%d", i, vita.payload.length));
                            sendReceivedAudio(vita.payload);//Resend the current data to the recorder to fill the gap
                        }
                        mutableLossPackets.postValue(lossCount);
                    }
                    //copyVoiceData(vita.payload);//
                    sendReceivedAudio(vita.payload);//Send audio to the recorder
                    playReceiveAudio(vita.payload);//Play the current audio data

                } else if (vita.classId64 == XIEGU_PING_CLASS_ID//Ping data
                        && vita.streamId == XIEGU_PING_Stream_Id
                        && vita.integerTimestamp == 1) {//Ping reply
                    mutablePing.postValue(System.currentTimeMillis() - vita.fracTimeStamp);
                } else if (vita.classId64 == XIEGU_METER_CLASS_ID//Meter data
                        && vita.streamId == XIEGU_METER_Stream_Id) {
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            meters.update(vita.payload);
                            mutableMeters.postValue(meters);
                            if (isPttOn) {
                                showAlert();
                            } else {
                                alcAlert = false;
                                swrAlert = false;
                            }
                            if (onReceiveStreamData != null) {
                                onReceiveStreamData.onReceiveMeter(meters);
                            }
                        }
                    }).start();

                }


            }
        };

        //The stream UDP port must be determined here
        streamClient = new RadioUdpClient(stream_port);
        streamClient.setOnUdpEvents(onUdpEvents);
        try {
            streamClient.setActivated(true);
            pingTimer.schedule(pingTask(), 1000, 1000);//Start the ping timer

        } catch (SocketException e) {
            ToastMessage.show(e.getMessage());
            e.printStackTrace();
            Log.d(TAG, "streamClient: " + e.getMessage());
        }


    }

    /**
     * On receiving audio data, pass it to the recorder
     *
     * @param data audio data
     */
    private void sendReceivedAudio(byte[] data) {
        if (onReceiveStreamData != null) {
            onReceiveStreamData.onReceiveAudio(data);
        }
    }

    /**
     * Handle received audio data
     *
     * @param data audio data
     */
    private void playReceiveAudio(byte[] data) {
        if (audioTrack != null) {//If audio playback is open, write the stream data
            audioTrack.write(data, 0, data.length, AudioTrack.WRITE_NON_BLOCKING);
        }
    }

    /**
     * Disconnect from the radio
     */
    public synchronized void disConnect() {
        if (tcpClient.isConnect()) {
            tcpClient.disconnect();
        }
        if (pingTimer != null) {
            pingTimer.cancel();
            pingTimer.purge();
            pingTimer = null;
        }
    }

    /**
     * Whether the radio is connected
     *
     * @return whether
     */
    public boolean isConnect() {
        return tcpClient.isConnect();
    }

    /**
     * Close audio
     */
    public void closeAudio() {
        if (audioTrack != null) {
            audioTrack.stop();
            audioTrack = null;
        }
    }


    /**
     * Event fired when data is received, here data from the TCP connection
     *
     * @param data data
     */
    private void onReceiveData(byte[] data) {

        if (data.length > 4) {//Check whether it is an old-style Icom command
            if ((data[0] == (byte) 0xfe) && (data[1] == (byte) 0xfe)
                    && ((data[2] == (byte) 0xe0) || data[3] == (byte) 0xe0)) {
                clearBufferData();
                return;
            }
        }
        String s = new String(data);
        if (!s.contains("\n")) {//No newline, the command line is not complete yet.
            buffer.append(s);
        } else {//There is at least one complete line, maybe more. Fire OnReceiveLine here
            String[] commands = s.split("\n");
            if (commands.length > 0) {//Append the first received line to the previously buffered command data
                buffer.append(commands[0]);
            }

            //First flush the buffered data
            doReceiveLineEvent(buffer.toString());
            clearBufferData();
            //Fire from the second line on, except the last; the last depends on whether it ends with a newline
            for (int i = 1; i < commands.length - 1; i++) {
                doReceiveLineEvent(commands[i]);
            }

            if (commands.length > 1) {//Handling of the last line for multi-line data
                if (s.endsWith("\n")) {//If it ends with a newline, or the buffer is not full (fully received), fire the event
                    doReceiveLineEvent(commands[commands.length - 1]);
                } else {//Does not end with a newline, the command is incomplete
                    buffer.append(commands[commands.length - 1]);
                }
            }
        }
    }


    /**
     * Event fired when a data line is received. Can fire two events:
     * 1. line data event onReceiveLineListener;
     * 2. command event onCommandListener.
     * <p>
     * //* @param line data line
     */
    private void doReceiveLineEvent(String line) {

        XieguResponse response = new XieguResponse(line);
        //Update the handle
        switch (response.responseStyle) {
            case VERSION:
                this.version = response.head.substring(1);
                break;
            case HANDLE:
                this.handle = Integer.parseInt(response.head.substring(1), 16);
                break;
            case RESPONSE:
                if (XieguCommand.AUDIO == response.xieguCommand) {//Reply to an audio command
                    setAudioInfo(response.resultContent);
                }
                if (onCommandListener != null) {
                    onCommandListener.onResponse(response);
                }
                break;
            case STATUS:

                if (response.resultCode == 0) {//Radio status changed
                    String status[] = response.resultContent.split(" ");
                    for (int i = 0; i < status.length; i++) {//Find the PTT state and set PTT
                        if (status[i].startsWith("ptt")) {//Check PTT
                            String temp[] = status[i].split("=");
                            isPttOn = temp[1].equalsIgnoreCase("on");
                        }

                        if (status[i].startsWith("play_volume")) {//Check PTT
                            String temp[] = status[i].split("=");
                            float vol = Integer.parseInt(temp[1].trim()) * 1.0f / 100f;
                            GeneralVariables.volumePercent = vol;
                            GeneralVariables.mutableVolumePercent.postValue(vol);
                        }
                    }
                }

                if (onStatusListener != null) {
                    onStatusListener.onStatus(response);
                }
                break;
        }

    }

    /**
     * Get the radio audio info
     *
     * @param result reply
     */
    private void setAudioInfo(String result) {
        String[] keys = result.split(" ");
        for (int i = 0; i < keys.length; i++) {
            String[] val = keys[i].split("=");
            if (val[0].equalsIgnoreCase("period")) period = Integer.parseInt(val[1]) / 1000;
            if (val[0].equalsIgnoreCase("frames")) frames = Integer.parseInt(val[1]);
        }
        Log.d(TAG, String.format("set audio para:frames=%d,period=%d", frames, period));
    }

    public synchronized void sendData(byte[] data) {
        tcpClient.sendByte(data);
    }

    /**
     * Build a command. Sequence rule: the last 3 digits are the command type; sequence / 1000 is the real sequence number
     *
     * @param command    command type
     * @param cmdContent command content
     */
    @SuppressLint("DefaultLocale")
    public void sendCommand(XieguCommand command, String cmdContent) {
        if (tcpClient.isConnect()) {
            commandSeq++;
            xieguCommand = command;
            commandStr = String.format("C%05d%03d|%s\n", commandSeq, command.ordinal()
                    , cmdContent);
            tcpClient.sendByte(commandStr.getBytes());
            Log.d(TAG, "sendCommand: " + commandStr);
        }
    }

    public synchronized void commandPTTOnOff(boolean on) {
        if (on) {
            sendCommand(XieguCommand.PTT, "ptt on");
        } else {
            sendCommand(XieguCommand.PTT, "ptt off");
        }
    }

    /**
     * TX sample rate is 12000, mono, 16-bit
     *
     * @param data audio
     */
    /** Bumped per transmission: a stream from a cancelled transmission stops when a new one starts. */
    private final java.util.concurrent.atomic.AtomicInteger txGeneration = new java.util.concurrent.atomic.AtomicInteger();
    public void sendWaveData(float[] data, AudioDelivery delivery) {
        if (data == null || data.length == 0) return;
        delivery.expect((data.length + frames - 1) / frames);
        final int generation = txGeneration.incrementAndGet();
        Log.d(TAG, String.format("send wav data,len:%d....", data.length));
        short[] temp = new short[data.length];
        //Incoming audio is LPCM, 32-bit float, 12000Hz
        //X6100 audio format is LPCM 16-bit int, 12000Hz
        //Convert float to 16-bit int
        for (int i = 0; i < data.length; i++) {
            float x = data[i];
            if (x > 1.0)
                x = 1.0f;
            else if (x < -1.0)
                x = -1.0f;
            temp[i] = (short) (x * 32767.0);
        }
        short[] payload = new short[frames];

        VITA vita = new VITA(VitaPacketType.EXT_DATA_WITH_STREAM
                , VitaTSI.TSI_OTHER
                , VitaTSF.TSF_SAMPLE_COUNT
                , 0
                , 0x84000001
                , 0x584945475500A1L);

        vita.packetCount = 0;
        vita.integerTimestamp = 0;
        vita.fracTimeStamp = payload.length * 2L;


        try {
            int count = 0;
            int a = 0;
            long nextPacket = System.nanoTime();
            while (count < temp.length) {
                Arrays.fill(payload, (short) 0);//Zero the array

                if (!pttRequested || txGeneration.get() != generation) break;
                if (data.length - count > frames) {
                    System.arraycopy(temp, count, payload, 0, frames);
                    count = count + frames;
                } else {
                    System.arraycopy(temp, count, payload, 0, temp.length - count);
                    count = temp.length;
                }
                streamClient.sendData(vita.audioShortDataToVita(vita.packetCount, payload), rig_ip, stream_port, delivery);
                nextPacket += period * 1_000_000L;
                java.util.concurrent.locks.LockSupport.parkNanos(nextPacket - System.nanoTime());
                a++;
            }


        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Clear buffered data
     */
    private void clearBufferData() {
        buffer.setLength(0);
    }

    /**
     * Open audio in stream mode; play data as the audio stream arrives
     */
    public void openAudio() {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat myFormat = new AudioFormat.Builder().setSampleRate(12000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
        int mySession = 0;
        audioTrack = new AudioTrack(attributes, myFormat
                //, 12000 * 4, AudioTrack.MODE_STREAM
                , 768 * 2 * 4, AudioTrack.MODE_STREAM//One X6100 audio period is 64 ms, 768*2 bytes total
                , mySession);
        audioTrack.play();
    }

    public OnTcpConnectStatus getOnTcpConnectStatus() {
        return onTcpConnectStatus;
    }

    public void setOnTcpConnectStatus(OnTcpConnectStatus onTcpConnectStatus) {
        this.onTcpConnectStatus = onTcpConnectStatus;
    }

    public OnReceiveStreamData getOnReceiveStreamData() {
        return onReceiveStreamData;
    }

    public void setOnReceiveStreamData(OnReceiveStreamData onReceiveStreamData) {
        this.onReceiveStreamData = onReceiveStreamData;
    }

    public OnStatusListener getOnStatusListener() {
        return onStatusListener;
    }

    public void setOnStatusListener(OnStatusListener onStatusListener) {
        this.onStatusListener = onStatusListener;
    }

    public OnCommandListener getOnCommandListener() {
        return onCommandListener;
    }

    public void setOnCommandListener(OnCommandListener onCommandListener) {
        this.onCommandListener = onCommandListener;
    }

    public OnReceiveDataListener getOnReceiveDataListener() {
        return onReceiveDataListener;
    }

    public void setOnReceiveDataListener(OnReceiveDataListener onReceiveDataListener) {
        this.onReceiveDataListener = onReceiveDataListener;
    }


//**************Interfaces**********************

    /**
     * When TCP receives data
     */
    public interface OnReceiveDataListener {
        void onDataReceive(byte[] data);
    }

    /**
     * When TCP connection state changes
     */
    public interface OnTcpConnectStatus {
        void onConnectSuccess(RadioTcpClient tcpClient);

        void onConnectFail(RadioTcpClient tcpClient);

        void onConnectionClosed(RadioTcpClient tcpClient);
    }

    /**
     * Event when stream data is received
     */
    public interface OnReceiveStreamData {
        void onReceiveAudio(byte[] data);//Audio data

        void onReceiveIQ(byte[] data);//IQ data

        void onReceiveFFT(VITA vita);//Spectrum data

        void onReceiveMeter(X6100Meters meters);//Meter data

        void onReceiveUnKnow(byte[] data);//Unknown data
    }

    /**
     * When a command reply is received
     */
    public interface OnCommandListener {
        void onResponse(XieguResponse response);
    }

    public interface OnStatusListener {
        void onStatus(XieguResponse response);
    }
    //*******************************************


    /**
     * Base class for radio TCP reply data
     */
    public static class XieguResponse {
        private static final String TAG = "XieguResponse";
        public XieguResponseStyle responseStyle;
        public String head;//Message header
        public int resultCode;//Result code
        public String resultContent;//Extended message; some replies have 3 parts, take the 3rd
        public String rawData;//Raw data
        public int seq_number;//32-bit int, command sequence number

        public XieguCommand xieguCommand = XieguCommand.UNKNOW;


        public XieguResponse(String line) {
            rawData = line;
            char header;
            if (line.length() > 0) {
                header = line.toUpperCase().charAt(0);
            } else {
                header = 0;
            }
            switch (header) {
                case 'S':
                    responseStyle = XieguResponseStyle.STATUS;
                    getHeadAndContent(line, "\\|");//Get the command header, value and content

                    break;
                case 'R':
                    responseStyle = RESPONSE;
                    getHeadAndContent(line, "\\|");
                    try {
                        seq_number = Integer.parseInt(head.substring(1));//Parse the command sequence number
                        xieguCommand = XieguCommand.values()[seq_number % 1000];
                    } catch (NumberFormatException e) {
                        e.printStackTrace();
                        Log.e(TAG, "XieguResponse parseInt seq_number exception: " + e.getMessage());
                    }
                    break;
                case 'H':
                    responseStyle = XieguResponseStyle.HANDLE;
                    head = line;
                    resultContent = line;
                    Log.d(TAG, "XieguResponse: handle:" + line.substring(1));

                    break;
                case 'V':
                    responseStyle = XieguResponseStyle.VERSION;
                    head = line;
                    resultContent = line;
                    break;

                case 0:
                default:
                    responseStyle = XieguResponseStyle.UNKNOW;
                    break;
            }
        }


        /**
         * Split the message header and content, assigning them to head and content
         *
         * @param line  message
         * @param split separator
         */
        private void getHeadAndContent(String line, String split) {
            String[] temp = line.split(split);
            if (temp.length > 1) {
                head = temp[0];

                resultCode = Integer.parseInt(temp[1]);

            } else {
                head = "";
            }

            if (temp.length > 2) {
                resultContent = temp[2];
            } else {
                resultContent = "";
            }
        }
    }

}
