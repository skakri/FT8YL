package radio.yl3ask.ft8yl.rigs;

/**
 * IcomRig is the generic Icom radio control class. In WiFi mode the actual control goes through IComWifiConnector (extends WifiConnector)
 * IComWifiConnector holds the IComWifiRig that drives the radio
 */

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;

import radio.yl3ask.ft8yl.ft8transmit.GenerateFT8;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;

import radio.yl3ask.ft8yl.icom.IComPacketTypes;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.rigs.common.SWRConverter;

public class IcomRig extends CivRig {
    @Override public boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        sendCivData(IcomRigConstant.setOperationFrequency(ctrAddress, getCivAddress(), hz));
        readFreqFromRig();
        return true;
    }

    private static final String TAG = "IcomRig";

    private int alc = 0;
    private int swr = 0;
    private boolean alcMaxAlert = false;
    private boolean swrAlert = false;
    private final ScheduledExecutorService radioCommands;
    private final boolean supportsMeters;
    private final Object meterLock = new Object();
    private ScheduledFuture<?> meterPoll;
    private long meterGeneration;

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

    @Override protected int networkAudioSampleRate() { return 12000; }

    @Override protected void traceFrame(byte[] frame) {
        SSE_receiveData(TAG, byteToStr(frame));
    }

    @Override protected void meter(int type, byte[] payload) {
        int value = IcomRigConstant.twoByteBcdToInt(payload);
        if (type == IcomRigConstant.CMD_READ_METER_ALC) alc = value;
        if (type == IcomRigConstant.CMD_READ_METER_SWR) {
            swr = value;
            swrFloat = swrConv.convert(swr);
            SSE_readSwr(TAG, swrFloat);
            GeneralVariables.setSwl(swrFloat);
        }
        showAlert();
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

    @Override public void setConnector(BaseRigConnector connector) {
        synchronized (meterLock) {
            stopMeters();
            super.setConnector(connector);
            if (!supportsMeters || !connector.isConnected()) return;
            long generation = meterGeneration;
            meterPoll = radioCommands.scheduleWithFixedDelay(
                    () -> pollMeters(connector, generation), 0,
                    IComPacketTypes.METER_TIMER_PERIOD_MS, TimeUnit.MILLISECONDS);
        }
    }

    private void pollMeters(BaseRigConnector connector, long generation) {
        synchronized (meterLock) {
            if (!meterConnected(connector, generation) || !isPttOn()) return;
            GeneralVariables.sendToSSE(TAG, "D", "➡️sendCivData getSWRState");
            connector.sendData(IcomRigConstant.getSWRState(ctrAddress, getCivAddress()));
            if (!meterConnected(connector, generation) || !isPttOn()) return;
            GeneralVariables.sendToSSE(TAG, "D", "➡️sendCivData getALCState");
            connector.sendData(IcomRigConstant.getALCState(ctrAddress, getCivAddress()));
        }
    }

    private boolean meterConnected(BaseRigConnector connector, long generation) {
        if (generation != meterGeneration) return false;
        if (connector.isConnected()) return true;
        // Login failure and UDP errors can close Wi-Fi without onDisconnecting().
        stopMeters();
        return false;
    }

    private void stopMeters() {
        meterGeneration++;
        if (meterPoll != null) meterPoll.cancel(false);
        meterPoll = null;
    }

    @Override public void onDisconnecting() {
        synchronized (meterLock) {
            stopMeters();
        }
        super.onDisconnecting();
    }

    public String getFrequencyStr() {
        return BaseRigOperation.getFrequencyStr(getFreq());
    }


    public IcomRig(int civAddress, boolean newRig, ScheduledExecutorService radioCommands) {
        LogExt.d(TAG, "IcomRig: Create.");
        this.supportsMeters = newRig;
        this.radioCommands = radioCommands;
		super.SendtoSSE("➡️ setCivAddress:"+civAddress );
        setCivAddress(civAddress);
    }
}
