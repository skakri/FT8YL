package radio.yl3ask.ft8yl.rigs;

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.connector.X6100Connector;

import radio.yl3ask.ft8yl.ft8transmit.GenerateFT8;
import radio.yl3ask.ft8yl.Ft8DecodedMessage;

import radio.yl3ask.ft8yl.ui.ToastMessage;


/**
 * XieGu6100 ft8cns mode, network only, so check for it when setting up baseRig
 */
public class XieGu6100NetRig extends BaseRig {
    @Override public boolean tuneNetworkReceive(long hz) {
        if (!isConnected()) return false;
        ((X6100Connector)getConnector()).getXieguRadio().commandTuneFreq(hz);
        return true;
    }

    private static final String TAG = "x6100RigNet";

    //private final int ctrAddress = 0xE0;//Receive address, default 0xE0; radio replies may also use 0x00




    @Override
    public void setPTT(boolean on) {
        super.setPTT(on);
        if (getConnector() != null) {
                getConnector().setPttOn(on);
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
            X6100Connector x6100Connector =(X6100Connector)getConnector();
            x6100Connector.getXieguRadio().commandSetMode("u-dig",1);
        }
    }

    @Override
    public void setFreqToRig() {
        if (getConnector() != null) {
            X6100Connector x6100Connector =(X6100Connector)getConnector();
            x6100Connector.getXieguRadio().commandTuneFreq(getFreq());
        }
    }


    @Override
    public void onReceiveData(byte[] data) {
        //Command parsing is all done in X6100Radio, nothing to do here
    }

    @Override
    public void sendWaveData(Ft8Message message, AudioDelivery delivery) {//Send audio data to the radio, for network mode
        if (getConnector() != null) {//Pass the generated audio data to the Connector,
            //If ft8cns, send a91 packets
            if (GeneralVariables.instructionSet == InstructionSet.XIEGU_6100_FT8CNS){
				//ToastMessage.show("Need to implment generate A91!!!!");
                //Log.e(TAG,"generate A91");
				
                getConnector().sendFt8A91(Ft8DecodedMessage.generateA91(message,true)
                        ,message.freq_hz);
						
            }else {//Otherwise send audio data normally
                //float[] data = GenerateFT8.generateFt8(message, GeneralVariables.getBaseFrequency()
                //        , 12000);//Radio TX audio sample rate here is 12000
						
				float[] data = Ft8DecodedMessage.generateFt8(message, message.freq_hz
                        , 12000,GeneralVariables.isFT4);//Radio TX audio sample rate here is 12000		
						
						
                getConnector().sendWaveData(data, delivery);
            }
        }
    }

    @Override
    public void readFreqFromRig() {//Get the frequency from X6100Radio status, no frequency query command needed here

    }

    @Override
    public String getName() {
        return "XIEGU X6100 series";
    }

    public XieGu6100NetRig(int civAddress) {
        Log.d(TAG, "x6100RigNet: Create.");
        setCivAddress(civAddress);
    }
}
