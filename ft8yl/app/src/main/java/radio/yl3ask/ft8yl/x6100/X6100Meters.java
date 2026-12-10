package radio.yl3ask.ft8yl.x6100;

import android.annotation.SuppressLint;

import androidx.annotation.NonNull;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.flex.VITA;

public class X6100Meters {
    private final String TAG = "X6100Meters";
    public float sMeter;
    public float power;
    public float swr;
    public float alc;
    public float volt;
    public float max_power;
    public short tx_volume;
    public short af_level;//Radio volume

    /*
    Scale used by the newer 6100 firmware
    S-Meter:
    0000=S0,0120=S9,0242=S9+60dB
    SWR-Meter:
    0000=1.0,0048=1.5,0080=2.0,0120=3.0
    Volt-Meter:
    0000=0V,0075=5V,0241=16V
     */

    public X6100Meters() {

    }

    public synchronized void update(byte[] meterData) {
        for (int i = 0; i < meterData.length / 4; i++) {
            short index = VITA.readShortDataBigEnd(meterData, i * 4);
            short value = VITA.readShortDataBigEnd(meterData, i * 4 + 2);
            setValues(index, value);
        }
    }

    /**
     * Convert the S-meter value from the X6100 to dBm
     *
     * @param value value
     * @return dBm value
     */
    public static float getMeter_dBm(float value) {
        if (value <= 0) {
            return -150f;
        } else if (value <= 120f) {
            return (value * 54f / 120f - 129f);
        } else if (value < 242) {
            return (value * 60f) / (242f - 120f) - 120f * 60f / (242f - 120f);

        } else {
            return 0;
        }
    }

    /**
     * Compute supply voltage, 0-16V
     *
     * @param value value
     * @return voltage
     */
    public static float getMeter_volt(float value) {
        if (value <= 75) {
            return value / 25f;
        } else {
            return (value - 75f) * 11 / 166f + 5;
        }
    }

    /**
     * Convert signal strength in dBm to an S-meter value
     *
     * @param fval dBm
     * @return meter value
     */
    private static float getMeters(float fval) {
        float val;
        if (fval < -123.0) {
            val = 0;
        } else if (fval <= -75.0f) { // S1~S9
            val = (129.0f + fval) * 120.0f / 54.0f;
        } else if (fval <= -15.0f) { // S9+10~60
            val = 120.0f + (75.0f + fval) * (242.0f - 120.0f) / 60.0f;
        } else {
            val = 242f;// max
        }
        return val;
    }

    /**
     * X6100 mapping of SWR 1-inf (25.5) to 0-255
     *
     * @param fval raw SWR
     * @return converted value
     */
    private static float get6100SWR(float fval) {
        int val;
        if (fval <= 1.5f) {//SWR below 1.5 (maps to 0-48)
            val = Math.round((fval - 1.0f) * (48.0f / 0.5f));
        } else if (fval <= 2.0f) {//SWR 1.5-2.0 (maps to 49-80)
            val = Math.round((fval - 1.5f) * (80.0f - 48.0f) / 0.5f + 48.0f);
        } else if (fval <= 3.0) {//SWR 2.0-3.0 (maps to 81-120)
            val = Math.round((fval - 2.0f) * (120.0f - 80.0f) + 80.0f);
        } else {//SWR above 3.0 to inf (maps to 121-255)
            val = Math.round((fval - 3.0f) * (255.0f - 120.0f) / (25.5f - 3.0f) + 120.0f);
        }
        //Clamp the range
        if (val > 255) {
            val = 255;
        } else if (val < 0) {
            val = 0;
        }
        return val;
    }

    /**
     * Convert the 6100 SWR (0-255) to the real SWR value
     * The 6100 value is 0-255 in 4 segments covering: 1-1.5, 1.5-2.0, 2.0-3.0, 3.0-inf (actually 25.5)
     * 1-1.5 (0-48), 1.5-2.0 (48-80), 2.0-3.0 (80-120), 3.0-inf (actually 25.5) (120-255)
     * @param fval converted value
     * @return real SWR value
     */
    private static float getSWR(float fval) {
        float val;
        if (fval <= 48.0f) {//1~1.5
            val = fval / 96.0f + 1;
        } else if (fval <= 80.0f) {//1.5~2.0
            val = (fval - 48.0f) / 64.0f + 1.5f;
        } else if (fval < 120.0f) {//2.0~3.0
            val = (fval - 80.0f) / 40.0f + 2.0f;
        } else {//3.0-inf (25.5)
            val = (fval - 120.0f) / 125.0f * (25.5f - 3.0f) + 3.0f;
        }
        return val;
    }


    private void setValues(short index, short value) {
        switch (index) {
            case 0://sMeter
                sMeter = value;
                break;
            case 1://power
                power = (25 / 255f) * value * 10;
                break;
            case 2://swr
                //The 6100 value is 0-255 in 4 segments covering: 1-1.5, 1.5-2.0, 2.0-3.0, 3.0-inf (actually 25.5)
                //1-1.5 (0-48), 1.5-2.0 (48-80), 2.0-3.0 (80-120), 3.0-inf (120-255)
                swr = getSWR(value * 1.0f);
                break;
            case 3://Raw ALC is 0-255, the radio sends the converted value 0-120
                alc = 120-value * 1.0f;
                //Log.e(TAG,String.format("alc:%d",value));
                break;
            case 4:
                volt = getMeter_volt(value);
                break;
            case 5:
                max_power = value / 25.5f;
                //Log.e(TAG,String.format("max power:%d",value));
                break;
            case 6:
                tx_volume = value;
                break;
            case 7:
                af_level = value;
                break;
            default:
        }
    }

    @SuppressLint("DefaultLocale")
    @NonNull
    @Override
    public String toString() {
        //return String.format("S.Meter: %.1f dBm\nSWR: %s\nALC: %.1f\nVolt: %.1fV\nTX power: %.1f W\nMax tx power: %.1f\nTX volume:%d%%"
        return String.format(GeneralVariables.getStringFromResource(R.string.xiegu_meter_info)
                , getMeter_dBm(sMeter)
                , swr > 8 ? "∞" : String.format("%.1f", swr)
                , alc
                , volt
                , power
                , max_power
                , tx_volume
        );
        //"Signal: %.1f dBm\nSWR: %s\nALC: %.1f\nVoltage: %.1fV\nTX power: %.1f W\nMax TX power: %.1f\nTX volume:%d%%"
    }
}
