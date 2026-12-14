package radio.yl3ask.ft8yl.rigs;

/**
 * IcomRig is the generic Icom radio control class. In WiFi mode the actual control goes through IComWifiConnector (extends WifiConnector)
 * IComWifiConnector holds the IComWifiRig that drives the radio
 */

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;

import radio.yl3ask.ft8yl.ft8transmit.GenerateFT8;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;

import radio.yl3ask.ft8yl.icom.IComPacketTypes;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.util.Timer;
import java.util.TimerTask;

import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.rigs.common.SWRConverter;

public class IcomRig extends BaseRig {
    @Override public boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        sendCivData(IcomRigConstant.setOperationFrequency(ctrAddress, getCivAddress(), hz));
        readFreqFromRig();
        return true;
    }

    private static final String TAG = "IcomRig";

    private final int ctrAddress = 0xE0;//Receive address, default 0xE0; radio replies may also use 0x00
    private byte[] dataBuffer = new byte[0];//Data buffer
    private int alc = 0;
    private int swr = 0;
    private boolean alcMaxAlert = false;
    private boolean swrAlert = false;
    private Timer meterTimer;//Timer for meter polling

    private boolean oldVersion=false;//For old radios that may not support SWR queries
    //private boolean isPttOn = false;
	
	
	

	// BV6LC 2025/11/16 added SWR reading
	private int swrInt=0;
	private float swrFloat=0f;
	
	private static final SWRConverter.CalEntry[] ICOM_SWR_TABLE = {
		new SWRConverter.CalEntry(0,   1.0f),
		new SWRConverter.CalEntry(48,  1.5f),
		new SWRConverter.CalEntry(80,  2.0f),
		new SWRConverter.CalEntry(120, 3.0f),
		new SWRConverter.CalEntry(255, 5.0f) // Highest value
	};
	private final SWRConverter swrConv = new SWRConverter(ICOM_SWR_TABLE);
	
	
	

    @Override
    public void setPTT(boolean on) {
        super.setPTT(on);
        //isPttOn = on;
        alcMaxAlert = false;
        swrAlert = false;
        if (on) {
            //Fix the connection mode (0x03 wlan, 01 usb, 0x02 usb+mic) so audio is sent to the radio
            if (GeneralVariables.connectMode == ConnectMode.NETWORK) {
                sendCivData(IcomRigConstant.setConnectorDataMode(ctrAddress, getCivAddress(), (byte) 0x03));
            } else if (GeneralVariables.connectMode == ConnectMode.USB_CABLE) {
                sendCivData(IcomRigConstant.setConnectorDataMode(ctrAddress, getCivAddress(), (byte) 0x01));
            } else {
                sendCivData(IcomRigConstant.setConnectorDataMode(ctrAddress, getCivAddress(), (byte) 0x02));
            }
        }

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
                //case ControlMode.NETWORK:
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
            //Older Icom radios may not support USB-D, so set USB mode first and then USB-D;
            // if USB-D is unsupported, its command is ignored and the radio stays in USB mode
            //getConnector().sendData(IcomRigConstant.setOperationMode(ctrAddress
            // , getCivAddress(), IcomRigConstant.USB));//usb
            getConnector().sendData(IcomRigConstant.setOperationDataMode(ctrAddress
                    , getCivAddress(), IcomRigConstant.USB));//usb-d
        }
    }

    private void sendCivData(byte[] data) {
        if (getConnector() != null) {
            getConnector().sendData(data);
        }
    }

    @Override
    public void setFreqToRig() {
        if (getConnector() != null) {
			
			SSE_setFreqToRig ( TAG , IcomRigConstant.setOperationFrequency(ctrAddress, getCivAddress(), getFreq()) ); //Set frequency
            getConnector().sendData(IcomRigConstant.setOperationFrequency(ctrAddress
                    , getCivAddress(), getFreq()) );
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

    @Override
    protected int networkAudioSampleRate() {
        return 12000; // Icom network audio
    }

    private void analysisCommand(byte[] data) {
        int headIndex = getCommandHead(data);
        if (headIndex == -1) {//No command header
            return;
        }
        IcomCommand icomCommand;
        if (headIndex == 0) {
            icomCommand = IcomCommand.getCommand(ctrAddress, getCivAddress(), data);
        } else {
            byte[] temp = new byte[data.length - headIndex];
            System.arraycopy(data, headIndex, temp, 0, temp.length);
            icomCommand = IcomCommand.getCommand(ctrAddress, getCivAddress(), temp);
        }
        if (icomCommand == null) {
            return;
        }

        //Currently only react to frequency and mode messages
        switch (icomCommand.getCommandID()) {

            case IcomRigConstant.CMD_SEND_FREQUENCY_DATA://Frequency data
            case IcomRigConstant.CMD_READ_OPERATING_FREQUENCY:
                //Get frequency
                //ToastMessage.show(byteToStr(icomCommand.getData(false)));
                long hz = icomCommand.getFrequency(false);
                if (hz > 0) setFreq(hz);
                break;
            case IcomRigConstant.CMD_SEND_MODE_DATA://Mode data
            case IcomRigConstant.CMD_READ_OPERATING_MODE:
                break;
            case IcomRigConstant.CMD_READ_METER://Read meter//Only implemented for network mode, may be added for serial later
                if (icomCommand.getSubCommand() == IcomRigConstant.CMD_READ_METER_ALC) {
                    alc = IcomRigConstant.twoByteBcdToInt(icomCommand.getData(true));
                }
                if (icomCommand.getSubCommand() == IcomRigConstant.CMD_READ_METER_SWR) {
                    swr = IcomRigConstant.twoByteBcdToInt(icomCommand.getData(true));
					swrFloat = swrConv.convert(swr);
					
					SSE_readSwr(TAG, swrFloat);
					GeneralVariables.setSwl(swrFloat);
                }
                showAlert();//Check whether meter values are in the alert range
                break;
            case IcomRigConstant.CMD_CONNECTORS:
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
        if (alc > IcomRigConstant.alc_alert_max) {//No ALC warning in network mode
            if (!alcMaxAlert) {
                alcMaxAlert = true;
                ToastMessage.show(GeneralVariables.getStringFromResource(R.string.alc_high_alert));
            }
        } else {
            alcMaxAlert = false;
        }

    }

    @Override
    public void onReceiveData(byte[] data) {
        //ToastMessage.show(byteToStr(data));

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
		
		SSE_receiveData(TAG, byteToStr(dataBuffer)); // received reply
		
		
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
    public void readFreqFromRig() {
        if (getConnector() != null) {
			SSE_readFreqFromRig( TAG , IcomRigConstant.setReadFreq(ctrAddress, getCivAddress()) ); //➡️Read frequency
            getConnector().sendData(IcomRigConstant.setReadFreq(ctrAddress, getCivAddress()));
        }
    }

    @Override
    public String getName() {
        return "ICOM series";
    }

    public void startMeterTimer() {
        meterTimer = new Timer();
        meterTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (isPttOn() && !oldVersion) {//Measure while PTT is pressed, and not on old radios
					
					GeneralVariables.sendToSSE(TAG , "D", "➡️sendCivData getSWRState");
                    sendCivData(IcomRigConstant.getSWRState(ctrAddress, getCivAddress()));
					
					GeneralVariables.sendToSSE(TAG , "D", "➡️sendCivData getALCState");
                    sendCivData(IcomRigConstant.getALCState(ctrAddress, getCivAddress()));
                }
            }
        }, 0, IComPacketTypes.METER_TIMER_PERIOD_MS);
    }


    public String getFrequencyStr() {
        return BaseRigOperation.getFrequencyStr(getFreq());
    }


    public IcomRig(int civAddress,boolean newRig) {
        LogExt.d(TAG, "IcomRig: Create.");
        this.oldVersion = !newRig;
		super.SendtoSSE("➡️ setCivAddress:"+civAddress );
        setCivAddress(civAddress);
        startMeterTimer();
    }
}
