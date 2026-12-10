package radio.yl3ask.ft8yl.rigs;

import static radio.yl3ask.ft8yl.GeneralVariables.QUERY_FREQ_TIMEOUT;
import static radio.yl3ask.ft8yl.GeneralVariables.START_QUERY_FREQ_DELAY;

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;

import radio.yl3ask.ft8yl.ft8transmit.GenerateFT8;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;
import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.util.Timer;
import java.util.TimerTask;

public class XieGu6100Rig extends BaseRig {
    @Override public boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        getConnector().sendData(IcomRigConstant.setOperationFrequency(ctrAddress, getCivAddress(), hz));
        readFreqFromRig();
        return true;
    }

    private static final String TAG = "x6100Rig";

    private final int ctrAddress = 0xE0;//Receive address, default 0xE0; radio replies may also use 0x00
    private byte[] dataBuffer = new byte[0];//Data buffer
    private int swr = 0;
	private int alc = 0;
	private boolean alcMaxAlert = false;
    private boolean alcMinAlert = false;
	
    private boolean swrAlert = false;
    private Timer readFreqTimer = new Timer();

    private TimerTask readTask() {
        return new TimerTask() {
            @Override
            public void run() {
                try {
                    if (!isConnected()) {
                        readFreqTimer.cancel();
                        readFreqTimer.purge();
                        readFreqTimer = null;
                        return;
                    }
                    if (isPttOn()){
                        readSWRMeter();
                    }else {
                        readFreqFromRig();
                    }

                } catch (Exception e) {
                    Log.e(TAG, "readFreq or meter error:" + e.getMessage());
                }
            }
        };
    }


    @Override
    public void setPTT(boolean on) {
        super.setPTT(on);

        if (getConnector() != null) {

            if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
                getConnector().setPttOn(on);
                return;
            }

            switch (getControlMode()) {
                case ControlMode.CAT://Via CI-V command
                    getConnector().setPttOn(IcomRigConstant.setPTTState(ctrAddress, getCivAddress()
                            , on ? IcomRigConstant.PTT_ON : IcomRigConstant.PTT_OFF));
                    break;
                case ControlMode.RTS:
                case ControlMode.DTR:
                    getConnector().setPttOn(on);
                    break;
            }
        }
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
//            getConnector().sendData(IcomRigConstant.setOperationMode(ctrAddress
//                    , getCivAddress(), 1));//usb=1
            getConnector().sendData(IcomRigConstant.setOperationDataMode(ctrAddress
                    , getCivAddress(), IcomRigConstant.USB));//usb-d
        }
    }

    @Override
    public void setFreqToRig() {
        if (getConnector() != null) {
            getConnector().sendData(IcomRigConstant.setOperationFrequency(ctrAddress
                    , getCivAddress(), getFreq()));
        }
    }

    /**
     * Find the position of the command end; -1 if not found.
     *
     * @param data data
     * @return position
     */
    private int getCommandEnd(byte[] data) {
        for (int i = 0; i < data.length; i++) {
            if (data[i] == (byte) 0xFD) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Find the command header; -1 if not found, otherwise the position of the first FE of FE FE
     *
     * @param data data
     * @return position
     */
    private int getCommandHead(byte[] data) {
        if (data.length < 2) return -1;
        for (int i = 0; i < data.length - 1; i++) {
            if (data[i] == (byte) 0xFE && data[i + 1] == (byte) 0xFE) {
                return i;
            }
        }
        return -1;
    }

    private void analysisCommand(byte[] data) {
        int headIndex = getCommandHead(data);
        if (headIndex == -1) {//No command header
            return;
        }
        XieGu6100Command xieGu6100Command;
        if (headIndex == 0) {
            xieGu6100Command = XieGu6100Command.getCommand(ctrAddress, getCivAddress(), data);
        } else {
            byte[] temp = new byte[data.length - headIndex];
            System.arraycopy(data, headIndex, temp, 0, temp.length);
            xieGu6100Command = XieGu6100Command.getCommand(ctrAddress, getCivAddress(), temp);
        }
        if (xieGu6100Command == null) {
            return;
        }

        //Currently only react to frequency and mode messages
        switch (xieGu6100Command.getCommandID()) {
            case IcomRigConstant.CMD_SEND_FREQUENCY_DATA://Frequency data
            case IcomRigConstant.CMD_READ_OPERATING_FREQUENCY:
                //Get frequency
                long freqTemp = xieGu6100Command.getFrequency(false);
                if (freqTemp >= 500000 && freqTemp <= 250000000) {//Xiegu frequency range
                    setFreq(freqTemp);
                }
                break;
            case IcomRigConstant.CMD_SEND_MODE_DATA://Mode data
            case IcomRigConstant.CMD_READ_OPERATING_MODE:
                break;
            case IcomRigConstant.CMD_READ_METER://Read meter//Only implemented for network mode, may be added for serial later
                if (xieGu6100Command.getSubCommand() == IcomRigConstant.CMD_READ_METER_SWR) {
                    //Xiegu uses little-endian
                    int temp=IcomRigConstant.twoByteBcdToIntBigEnd(xieGu6100Command.getData(true));
                    if (temp!=255) {
                        swr = temp;//
                    }
                }
				
				if (xieGu6100Command.getSubCommand() == IcomRigConstant.CMD_READ_METER_ALC) {
                    //Xiegu uses little-endian
                    int temp = IcomRigConstant.twoByteBcdToIntBigEnd(xieGu6100Command.getData(true));
                    if (temp != 255) {
                        alc = temp;//
                    }
                }
				
                showAlert();//Check whether meter values are in the alert range

                break;
        }
    }


    private void showAlert() {
		
        if (GeneralVariables.enableswrAlcAlert && swr >= IcomRigConstant.swr_alert_max) {
            if (!swrAlert) {
                swrAlert = true;
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.swr_high_alert));
            }
        } else {
            swrAlert = false;
        }
		
		//Xiegu ALC value is within the specified range
        //ALC too high
        if (GeneralVariables.enableswrAlcAlert && (alc > IcomRigConstant.xiegu_alc_alert_max)
                ) {//No ALC warning in network mode
            if (!alcMaxAlert) {
                alcMaxAlert = true;
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.alc_high_alert));
            }
        } else {
            alcMaxAlert = false;
        }
        //ALC too low
        if (GeneralVariables.enableswrAlcAlert && (alc < IcomRigConstant.xiegu_alc_alert_min)
                ) {//No ALC warning in network mode
            if (!alcMinAlert) {
                alcMinAlert = true;
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.alc_low_alert));
            }
        } else {
            alcMinAlert = false;
        }

		
		
		
		
		
    }



    @Override
    public void onReceiveData(byte[] data) {
        int commandEnd = getCommandEnd(data);
        if (commandEnd <= -1) {//No command end
            byte[] temp = new byte[dataBuffer.length + data.length];
            System.arraycopy(dataBuffer, 0, temp, 0, dataBuffer.length);
            System.arraycopy(data, 0, temp, dataBuffer.length, data.length);
            dataBuffer = temp;
        } else {
            byte[] temp = new byte[dataBuffer.length + commandEnd + 1];
            System.arraycopy(dataBuffer, 0, temp, 0, dataBuffer.length);
            dataBuffer = temp;
            System.arraycopy(data, 0, dataBuffer, dataBuffer.length - commandEnd - 1, commandEnd + 1);
        }
        if (commandEnd != -1) {
            analysisCommand(dataBuffer);
        }
        dataBuffer = new byte[0];//Clear the buffer
        if (commandEnd <= -1 || commandEnd < data.length) {
            byte[] temp = new byte[data.length - commandEnd + 1];
            for (int i = 0; i < data.length - commandEnd - 1; i++) {
                temp[i] = data[commandEnd + i + 1];
            }
            dataBuffer = temp;
        }


    }

    @Override
    public void sendWaveData(Ft8Message message) {//Send audio data to the radio, for network mode
        if (getConnector() != null) {//Pass the generated audio data to the Connector,
            //If ft8cns, send a91 packets
            if (GeneralVariables.instructionSet == InstructionSet.XIEGU_6100_FT8CNS){
				ToastMessage.show("Need to implment generate A91!!!!");
				
				
                //Log.e(TAG,"generate A91");
				
                getConnector().sendFt8A91(Ft8DecodedMessage.generateA91(message,true)
                        ,message.freq_hz);
				
				
            }else {//Otherwise send audio data normally
                //float[] data = GenerateFT8.generateFt8(message, GeneralVariables.getBaseFrequency()
                //        , 12000);//Radio TX audio sample rate here is 12000
				float[] data = Ft8DecodedMessage.generateFt8(message, message.freq_hz
                        , 12000,GeneralVariables.isFT4);//Radio TX audio sample rate here is 12000		
						
						
                if (data == null) {
                    setPTT(false);
                    return;
                }
                getConnector().sendWaveData(data);
            }
        }
    }

    @Override
    public void readFreqFromRig() {
        if (getConnector() != null) {
            getConnector().sendData(IcomRigConstant.setReadFreq(ctrAddress, getCivAddress()));
            //getConnector().sendData(IcomRigConstant.setReadFreq(getCivAddress(), getCivAddress()));
        }
    }


    /**
     * Read SWR and ALC data
    */
    private void readSWRMeter() {
        if (getConnector() != null) {
            getConnector().sendData(IcomRigConstant.getSWRState(ctrAddress, getCivAddress()));
			getConnector().sendData(IcomRigConstant.getALCState(ctrAddress, getCivAddress()));
        }
    }

    @Override
    public String getName() {
        return "XIEGU X6100 series";
    }


    public String getFrequencyStr() {
        return BaseRigOperation.getFrequencyStr(getFreq());
    }

    public XieGu6100Rig(int civAddress) {
        Log.d(TAG, "XieGuRig: Create.");
        setCivAddress(civAddress);

        readFreqTimer.schedule(readTask(), START_QUERY_FREQ_DELAY, QUERY_FREQ_TIMEOUT);
    }
}
