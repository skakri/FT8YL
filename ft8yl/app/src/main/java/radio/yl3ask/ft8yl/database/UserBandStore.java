package radio.yl3ask.ft8yl.database;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;

public class UserBandStore {

    private static final String TAG = "UserBandStore";

    private static String getFileName(boolean isFT4) {
        return isFT4 ? "user_bands_ft4.json" : "user_bands_ft8.json";
    }

    private static File getFile(Context context, boolean isFT4) {
        return new File(context.getFilesDir(), getFileName(isFT4));
    }

    /** Read user-defined frequencies */
    public static List<OperationBand.Band> load(Context context, boolean isFT4) {
        List<OperationBand.Band> result = new ArrayList<>();
        File file = getFile(context, isFT4);

        if (!file.exists()) {
            return result;
        }

        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }

            JSONArray arr = new JSONArray(sb.toString());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                long band = o.getLong("band");
                String wave = o.getString("waveLength");

                OperationBand.Band b = new OperationBand.Band(band, wave);
                b.marked = true; // ⭐ user frequency marker
                result.add(b);
            }
        } catch (Exception e) {
            Log.e(TAG, "load failed", e);
        }

        return result;
    }

    private static void writeAll(Context context,
                                 List<OperationBand.Band> list,
                                 boolean isFT4) throws Exception {

        JSONArray arr = new JSONArray();
        for (OperationBand.Band b : list) {
            JSONObject o = new JSONObject();
            o.put("band", b.band);
            o.put("waveLength", b.waveLength);
            arr.put(o);
        }

        File file = getFile(context, isFT4);
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(file))) {
            bw.write(arr.toString(2));
        }
    }
}
