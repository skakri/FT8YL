package radio.yl3ask.ft8yl.callsign;
/**
 * Callsign info, used for location lookup
 *
 * @author BG7YOZ
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.util.Log;

import androidx.annotation.NonNull;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;

public class CallsignInfo {
    public static String TAG="CallsignInfo";
    public String CallSign;//callsign
    public String CountryNameEn;//country
    /** Kept only because the callsign database still has this column; no longer filled. */
    public String CountryNameCN;
    public int CQZone;//CQ zone
    public int ITUZone;//ITU zone
    public String Continent;//continent abbreviation
    public float Latitude;//latitude in degrees, + is north
    public float Longitude;//longitude in degrees, + is west
    public float GMT_offset;//local time offset from GMT
    public String DXCC;//DXCC prefix

    @SuppressLint("DefaultLocale")
    @NonNull
    @Override
    public String toString() {
        String country;
        country=CountryNameEn;

        //return String.format("Callsign:%s\nLocation:%s\nCQ zone:%d\nITU zone:%d\nContinent:%s\nLat/lon:%.2f,%.2f\nTime zone:%.0f\nDXCC prefix:%s"
        return String.format(GeneralVariables.getStringFromResource(R.string.callsign_info)
                , CallSign, country, CQZone, ITUZone, Continent, Longitude, Latitude, GMT_offset, DXCC);
    }


    public CallsignInfo(String callSign, String countryNameEn,
                        String countryNameCN, int CQZone, int ITUZone,
                        String continent, float latitude, float longitude,
                        float GMT_offset, String DXCC) {
        CallSign = callSign;
        CountryNameEn = countryNameEn;
        CountryNameCN = countryNameCN;
        this.CQZone = CQZone;
        this.ITUZone = ITUZone;
        Continent = continent;
        Latitude = latitude;
        Longitude = longitude;
        this.GMT_offset = GMT_offset;
        this.DXCC = DXCC;
    }

    public CallsignInfo(String s) {
        String[] info = s.split(":");
        if (info.length<9){
            Log.e(TAG,"Bad callsign data format: "+s);
            return;
        }
        CountryNameEn = info[0].replace("\n", "").trim();
        CQZone = Integer.parseInt(info[1].replace("\n", "").replace(" ", ""));
        ITUZone = Integer.parseInt(info[2].replace("\n", "").replace(" ", ""));
        Continent = info[3].replace("\n", "").replace(" ", "");
        Latitude = Float.parseFloat(info[4].replace("\n", "").replace(" ", ""));
        Longitude = Float.parseFloat(info[5].replace("\n", "").replace(" ", ""));
        GMT_offset = Float.parseFloat(info[6].replace("\n", "").replace(" ", ""));
        DXCC = info[7].replace("\n", "").replace(" ", "");
        CallSign= info[8].replace("\n", "").replace(" ", "");
    }
}

