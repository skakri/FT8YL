package radio.yl3ask.ft8yl.database;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import radio.yl3ask.ft8yl.rigs.BaseRigOperation;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

/**
 * Reads the list of available bands, stored in assets/bands.txt
 * @author BGY70Z
 * @date 2023-03-20
 * @date 2025/7/12 static operationBand
 */

public class OperationBand {
    private static final String TAG="OperationBand";
    private final Context context;
    private static OperationBand operationBand = null;

    public static long getDefaultBand() {
        return 14074000;
    }

    public static String getDefaultWaveLength() {
        return "20m";
    }

    public static ArrayList<Band> bandList = new ArrayList<>();
    public OperationBand(Context context,boolean isFT4) {
        //this.context = context;
		this.context = context.getApplicationContext(); //BV6LC
		
        //load band data into memory
        getBandsFromFile(isFT4);
    }

    public static OperationBand getInstance(Context context,boolean isFT4) {
        if (operationBand == null) {
            //operationBand=new OperationBand(context);
			operationBand=new OperationBand(context.getApplicationContext(),isFT4);
            return operationBand;
        } else {
            return operationBand;
        }
    }

	public static void clearInstance() { // BV6LC clear operationBand
		operationBand = null;
	}




    /**
     * Get operating band data by list index; if not found, return the default 14.074 (20m)
     * @param index index
     * @return
     */
    public Band getBandByIndex(int index){
        if (index==-1||index>=bandList.size()){
            return new Band(getDefaultBand(),getDefaultWaveLength());
        }else {
            return bandList.get(index);
        }
    }

    /**
     * Check whether the frequency is in the list; if not, add it to the bands
     * @param freq
     * @return
     */
	public static int getIndexByFreq(long freq, boolean isFT4) {
		return getIndexByFreq(freq, isFT4, true);
	} 
	 
    public static int getIndexByFreq(long freq	,boolean isFT4 , boolean autoadd){
        int result=-1;
        for (int i = 0; i < bandList.size(); i++) {
            if (bandList.get(i).band==freq){
                result=i;
                break;
            }
        }
        if (result==-1 && autoadd){
            bandList.add(new Band(freq, BaseRigOperation.getMeterFromFreq(freq)));
            result = bandList.size() - 1;
            

			
        }
        return result;
    }
    /**
     * Read the FT8 frequency list from bands.txt.
     */
    public void getBandsFromFile(boolean isFT4){
        AssetManager assetManager = context.getAssets();
        try {
            bandList.clear();
			String fileName = isFT4 ? "bands_ft4.txt" : "bands.txt";
            InputStream inputStream= assetManager.open(fileName);
			
            String[] st=getLinesFromInputStream(inputStream,"\n");
            for (int i = 0; i <st.length ; i++) {
                if (!st[i].contains(":")){
                    continue;
                }
               bandList.add(new Band(st[i]));
            }
            inputStream.close();
			
			// load user-defined bands
			bandList.addAll(
				UserBandStore.load(context, isFT4)
			);
			
			
        } catch (IOException e) {
            e.printStackTrace();
            Log.e(TAG, "Error reading the band list: "+e.getMessage() );
        }
    }
    public static String getBandInfo(int index){
        if (index>=bandList.size()){
            return bandList.get(0).getBandInfo();
        }else {
            return bandList.get(index).getBandInfo();
        }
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
    public static long getBandFreq(int index){
        //if (index>bandList.size()){
		if (index < 0 || index >= bandList.size()) {
            return 14074000;
        }
        return bandList.get(index).band;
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
