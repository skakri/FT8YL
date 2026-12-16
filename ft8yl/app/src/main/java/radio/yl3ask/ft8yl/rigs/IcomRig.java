package radio.yl3ask.ft8yl.rigs;

import static radio.yl3ask.ft8yl.AppContext.preferences;

/**
 * IcomRig is the generic Icom radio control class. In WiFi mode the actual control goes through IComWifiConnector (extends WifiConnector)
 * IComWifiConnector holds the IComWifiRig that drives the radio
 */


import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.BaseRigConnector;


import radio.yl3ask.ft8yl.icom.IComPacketTypes;

import java.util.concurrent.ScheduledExecutorService;

import radio.yl3ask.ft8yl.LogExt;

import radio.yl3ask.ft8yl.rigs.common.SWRConverter;

public class IcomRig extends NetworkCivRig {
    private static final String TAG = "IcomRig";

    private int alc = 0;
    private int swr = 0;
    private boolean alcMaxAlert = false;
    private boolean swrAlert = false;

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
        // Only network routes build this rig: take TX audio from the LAN (0x03), whatever the
        // connection setting says now, and key through the network connector.
        if (on && getConnector() != null) getConnector().sendData(IcomRigConstant.setConnectorDataMode(ctrAddress, getCivAddress(), (byte) 0x03));
        if (getConnector() != null) getConnector().setPttOn(on);
    }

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
		
        if (preferences().swrAlcAlert && swr >= IcomRigConstant.swr_alert_max) {
            if (!swrAlert) {
                swrAlert = true;
                meterWarning(R.string.swr_high_alert);
            }
        } else {
            swrAlert = false;
        }
        if (alc > IcomRigConstant.alc_alert_max) {//No ALC warning in network mode
            if (!alcMaxAlert) {
                alcMaxAlert = true;
                meterWarning(R.string.alc_high_alert);
            }
        } else {
            alcMaxAlert = false;
        }

    }

    @Override public void readFreqFromRig() {
        if (getConnector() != null) SSE_readFreqFromRig(TAG, IcomRigConstant.setReadFreq(ctrAddress, getCivAddress()));
        super.readFreqFromRig();
    }

    @Override
    public String getName() {
        return "ICOM series";
    }

    @Override void requestMeter(BaseRigConnector link, boolean swr) {
        GeneralVariables.sendToSSE(TAG, "D", swr ? "➡️sendCivData getSWRState" : "➡️sendCivData getALCState");
        super.requestMeter(link, swr);
    }

    public String getFrequencyStr() {
        return BaseRigOperation.getFrequencyStr(getFreq());
    }


    public IcomRig(int civAddress, ScheduledExecutorService radioCommands) {
        super(civAddress, radioCommands, false, 0, IComPacketTypes.METER_TIMER_PERIOD_MS);
        LogExt.d(TAG, "IcomRig: Create.");
		super.SendtoSSE("➡️ setCivAddress:"+civAddress );
    }
}
