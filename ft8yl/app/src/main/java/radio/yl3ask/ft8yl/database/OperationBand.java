package radio.yl3ask.ft8yl.database;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import radio.yl3ask.ft8yl.rigs.BaseRigOperation;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** The band catalog files: assets/bands.txt for FT8, assets/bands_ft4.txt for FT4. */
public final class OperationBand {
    private static final String TAG="OperationBand";

    private OperationBand() { }

    /** The listed dials for FT8 or FT4: bands.txt or bands_ft4.txt, then the user's own. */
    public static List<Band> load(Context context, boolean isFT4) {
        List<Band> bands = new ArrayList<>();
        AssetManager assetManager = context.getAssets();
        String fileName = isFT4 ? "bands_ft4.txt" : "bands.txt";
        try (InputStream inputStream = assetManager.open(fileName)) {
            String[] lines = getLinesFromInputStream(inputStream, "\n");
            if (lines != null) for (String line : lines) if (line.contains(":")) bands.add(new Band(line));
        } catch (IOException e) {
            Log.e(TAG, "Error reading the band list: " + e.getMessage());
        }
        bands.addAll(UserBandStore.load(context, isFT4));
        return bands;
    }

    public static String[] getLinesFromInputStream(InputStream inputStream, String deLimited) {
        try {
            byte[] bytes = new byte[inputStream.available()];
            inputStream.read(bytes);
            return (new String(bytes)).split(deLimited);
        }catch (IOException e){
            return null;
        }
    }
    public static class Band {
        public long band;
        public String waveLength;
        public boolean marked=false;

        public Band(long band, String waveLength) {
            this.band = band;
            this.waveLength = waveLength;
        }

        public Band(String s) {
            String[] info=s.split(":");
            marked= (info[0].equals("*"));
            band=Long.parseLong(info[1]);
            waveLength=info[info.length-1];
        }
        @SuppressLint("DefaultLocale")
        public String getBandInfo(){
                return String.format("%s %.3f MHz (%s)"
                        ,marked?"*":" "
                        ,(float)(band/1000000f)
                        ,waveLength);
        }
    }


}
