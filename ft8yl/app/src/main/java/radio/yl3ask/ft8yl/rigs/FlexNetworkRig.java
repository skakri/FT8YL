package radio.yl3ask.ft8yl.rigs;

import android.annotation.SuppressLint;
import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.flex.FlexCommand;
import radio.yl3ask.ft8yl.flex.FlexRadio;


import radio.yl3ask.ft8yl.ft8transmit.GenerateFT8;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;



public class FlexNetworkRig extends BaseRig {
    @Override public boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        commandSliceTune(0, String.format(java.util.Locale.ROOT, "%.6f", hz / 1000000.0));
        return true;
    }

    private static final String TAG = "FlexNetworkRig";
    private int commandSeq = 1;//指令的序列
    private FlexCommand flexCommand;
    private String commandStr;

    //private final int ctrAddress=0xE0;//接收地址，默认0xE0;电台回复命令有时也可以是0x00
    //private byte[] dataBuffer=new byte[0];//数据缓冲区
    @SuppressLint("DefaultLocale")
    public void sendCommand(FlexCommand command, String cmdContent) {
        if (getConnector().isConnected()) {
            commandSeq++;
            flexCommand = command;
            commandStr = String.format("C%d%03d|%s\n", commandSeq, command.ordinal()
                    , cmdContent);
            getConnector().sendData(commandStr.getBytes());
        }
    }


    @SuppressLint("DefaultLocale")
    public synchronized void commandSliceTune(int sliceOder, String freq) {
        sendCommand(FlexCommand.SLICE_TUNE, String.format("slice t %d %s", sliceOder, freq));
    }

    @SuppressLint("DefaultLocale")
    public synchronized void commandSliceSetMode(int sliceOder, FlexRadio.FlexMode mode) {
        sendCommand(FlexCommand.SLICE_SET_TX_ANT, String.format("slice s %d mode=%s", sliceOder, mode.toString()));
    }

    @Override
    public void setPTT(boolean on) {
        if (getConnector() == null) throw new IllegalStateException("Flex radio is not connected");
        getConnector().setPttOn(on);
        super.setPTT(on);

    }

    @Override
    public boolean isConnected() {
        if (getConnector() == null) {
            return false;
        }
        return getConnector().isConnected();
    }

    @Override
    public void setUsbModeToRig() {
        if (getConnector() != null) {
            commandSliceSetMode(0, FlexRadio.FlexMode.DIGU);//设置操作模式
        }
    }

    @SuppressLint("DefaultLocale")
    @Override
    public void setFreqToRig() {
        if (getConnector() != null) {
            commandSliceTune(0, String.format("%.3f", getFreq() / 1000000f));
        }
    }


    @Override
    public void onReceiveData(byte[] data) {
        //ToastMessage.show("--"+byteToStr(data));

    }

    @Override
    public void readFreqFromRig() {
        if (getConnector() != null) {
            //getConnector().sendData(IcomRigConstant.setReadFreq(ctrAddress, getCivAddress()));
        }
    }

    @Override
    public void sendWaveData(Ft8Message message) {

        if (getConnector() != null) {
            //float[] data = GenerateFT8.generateFt8(message, GeneralVariables.getBaseFrequency()
            //        , 24000);//flex音频的采样率是24000
            float[] data = Ft8DecodedMessage.generateFt8(message, GeneralVariables.getBaseFrequency()
                    , 24000,GeneralVariables.isFT4);//flex音频的采样率是24000					
					
					
            if (data == null) {
                setPTT(false);
                return;
            }
            getConnector().sendWaveData(data);
        }
    }

    @Override
    public String getName() {
        return "FlexRadio series";
    }


    public String getFrequencyStr() {
        return BaseRigOperation.getFrequencyStr(getFreq());
    }

    public FlexNetworkRig() {
        Log.d(TAG, "FlexRadio: Create.");
    }
}
