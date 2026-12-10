package radio.yl3ask.ft8yl.callsign;
/**
 * File operations for preprocessing the callsign database; callsigns come from CTY.DAT
 * @author BG7YOZ
 * @date 2023-03-20
 */

import android.content.Context;
import android.content.res.AssetManager;

import radio.yl3ask.ft8yl.GeneralVariables;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public class CallsignFileOperation {
    public static String TAG="CallsignFileOperation";

    /**
     * Read the callsign-to-country/region list from cty.dat in assets. The callsign field holds several comma-separated strings.
     * @param context used to call getAssets().
     * @return ArrayList<CallsignInfo> list of CallsignInfo
     */
    public static ArrayList<CallsignInfo> getCallSingInfoFromFile(Context context){
        ArrayList<CallsignInfo> callsignInfos=new ArrayList<>();


        AssetManager assetManager = context.getAssets();
        try {
            InputStream inputStream= assetManager.open("cty.dat");
            String[] st=getLinesFromInputStream(inputStream,";");
            for (int i = 0; i <st.length ; i++) {
                if (!st[i].contains(":")){
                    continue;
                }
                CallsignInfo callsignInfo=new CallsignInfo(st[i]);
                callsignInfos.add(callsignInfo);
            }

            inputStream.close();
            //Log.d(TAG,String.format("size:%d",st.length));
        } catch (IOException e) {
            e.printStackTrace();
        }
        return callsignInfos;
    }

    /**
     * Read a string from an InputStream
     * @param inputStream input stream
     * @param deLimited line separator.
     * @return String the string, or null on failure
     */
    public static String[] getLinesFromInputStream(InputStream inputStream, String deLimited) {
        try {
            byte[] bytes = new byte[inputStream.available()];
            inputStream.read(bytes);
            return (new String(bytes)).split(deLimited);
        }catch (IOException e){
            return null;
        }

    }

    public static Set<String> getCallsigns(String s){
        String[] ls=s.replace("\n","").split(",");
        Set<String> callsigns=new HashSet<>();
        for (int i = 0; i < ls.length ; i++) {
            if (ls[i].contains(")")) {
                //Log.d(TAG,ls[i]);
                ls[i] = ls[i].substring(0, ls[i].indexOf("("));
                //Log.d(TAG,ls[i]+"     (((");
            }
            if (ls[i].contains("[")) {
                //Log.d(TAG,ls[i]);
                ls[i] = ls[i].substring(0, ls[i].indexOf("["));
                //Log.d(TAG,ls[i]+"     [[[");
            }
            callsigns.add(ls[i].trim());
        }

        return callsigns;
    }
}
