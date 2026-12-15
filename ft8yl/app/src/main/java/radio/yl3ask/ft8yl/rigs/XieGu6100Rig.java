package radio.yl3ask.ft8yl.rigs;

import radio.yl3ask.ft8yl.connector.AudioDelivery;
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

public class XieGu6100Rig extends CivRig {
    @Override public boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        getConnector().sendData(IcomRigConstant.setOperationFrequency(ctrAddress, getCivAddress(), hz));
        readFreqFromRig();
        return true;
    }

    private static final String TAG = "x6100Rig";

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
    public void sendWaveData(Ft8Message message, AudioDelivery delivery) {//Send audio data to the radio, for network mode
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
                getConnector().sendWaveData(data, delivery);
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
