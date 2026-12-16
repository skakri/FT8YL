package radio.yl3ask.ft8yl.rigs;

import static radio.yl3ask.ft8yl.AppContext.preferences;

import static radio.yl3ask.ft8yl.GeneralVariables.QUERY_FREQ_TIMEOUT;
import static radio.yl3ask.ft8yl.GeneralVariables.START_QUERY_FREQ_DELAY;

import java.util.concurrent.ScheduledExecutorService;
import radio.yl3ask.ft8yl.R;

public class XieGu6100Rig extends NetworkCivRig {
    private int swr = 0;
	private int alc = 0;
	private boolean alcMaxAlert = false;
    private boolean alcMinAlert = false;
	
    private boolean swrAlert = false;

    @Override
    public void setPTT(boolean on) {
        super.setPTT(on);

        // Only the WFSERVER route builds this rig: key through the network connector.
        if (getConnector() != null) getConnector().setPttOn(on);
    }

    // Firmware 1.1.7 replies from 0xA4 even with the radio configured for 0x70.
    @Override protected boolean acceptsSource(int address) { return true; }

    @Override protected boolean acceptsFrequency(long hz) {
        return hz >= 500000 && hz <= 250000000;
    }

    @Override protected void meter(int type, byte[] payload) {
        int value = IcomRigConstant.twoByteBcdToIntBigEnd(payload);
        if (value == 255) return;
        if (type == IcomRigConstant.CMD_READ_METER_SWR) swr = value;
        if (type == IcomRigConstant.CMD_READ_METER_ALC) alc = value;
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
		
		//Xiegu ALC value is within the specified range
        //ALC too high
        if (preferences().swrAlcAlert && (alc > IcomRigConstant.xiegu_alc_alert_max)
                ) {//No ALC warning in network mode
            if (!alcMaxAlert) {
                alcMaxAlert = true;
                meterWarning(R.string.alc_high_alert);
            }
        } else {
            alcMaxAlert = false;
        }
        //ALC too low
        if (preferences().swrAlcAlert && (alc < IcomRigConstant.xiegu_alc_alert_min)
                ) {//No ALC warning in network mode
            if (!alcMinAlert) {
                alcMinAlert = true;
                meterWarning(R.string.alc_low_alert);
            }
        } else {
            alcMinAlert = false;
        }

		
		
		
		
		
    }

    @Override
    public String getName() {
        return "XIEGU X6100 series";
    }

    public String getFrequencyStr() {
        return BaseRigOperation.getFrequencyStr(getFreq());
    }

    public XieGu6100Rig(int civAddress, ScheduledExecutorService commands) {
        super(civAddress, commands, true, START_QUERY_FREQ_DELAY, QUERY_FREQ_TIMEOUT);
    }
}
