package radio.yl3ask.ft8yl.database;
/**
 * List of rig models. Data is in rigaddress.txt
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

public class RigNameList {
    private static final String TAG="RigNameList";
    private Context context;
    private static RigNameList rigNameList = null;


    public ArrayList<RigName> rigList = new ArrayList<>();

    public RigNameList(Context context) {
        this.context = context;
        //load rig data into memory
        getRigNamesFromFile();
    }

    public static RigNameList getInstance(Context context) {
        if (rigNameList == null) {
            return new RigNameList(context);
        } else {
            return rigNameList;
        }
    }

    /**
     * Get rig parameters by list index; if not found, return the empty default
     * @param index index
     * @return rig parameters
     */
    public RigName getRigNameByIndex(int index){
        if (index==-1||index>=rigList.size()){
            return new RigName("",0xA4,19200,0);
        }else {
            return rigList.get(index);
        }
    }

    /**
     * Read the rig parameter list from rigaddress.txt.
     */
    public void getRigNamesFromFile(){
        AssetManager assetManager = context.getAssets();
        try {
            InputStream inputStream= assetManager.open("rigaddress.txt");
            String[] st=getLinesFromInputStream(inputStream,"\n");
            rigList.add(new RigName("",0xA4,19200,0));
            for (int i = 0; i <st.length ; i++) {
                if (!st[i].contains(",")){
                    continue;
                }
               rigList.add(new RigName(st[i]));
            }
            inputStream.close();
        } catch (IOException e) {
            e.printStackTrace();
            Log.e(TAG, "Error reading the rig address list: "+e.getMessage() );
        }
    }
    public String getRigNameInfo(int index){
        return rigList.get(index).getName();
    }
    /**
     * Finds the saved rig by name, so an edited rigaddress.txt does not shift the
     * selection to another model. Falls back to the saved position.
     */
    public int getIndexByName(String name, int fallback) {
        if (name == null || name.isEmpty()) return fallback;
        if (fallback >= 0 && fallback < rigList.size() && getRigNameInfo(fallback).equals(name)) {
            return fallback;
        }
        for (int i = 0; i < rigList.size(); i++) {
            if (getRigNameInfo(i).equals(name)) return i;
        }
        return fallback;
    }

    public int getIndexByAddress(int addr){
        int index=-1;
        for (int i = 1; i <rigList.size() ; i++) {
            if (rigList.get(i).address==addr){
                index=i;
                break;
            }
        }
        if (index==-1){//if not found, return the first entry, "none"
            return 0;
        }else {
            return index;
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


    public static class RigName {
        public String modelName;
        public int address;//address
        public int bauRate;//baud rate
        public int instructionSet;//instruction set 0:icom,1:yaesu gen 2,2:yaesu gen 3

        public RigName(String modelName, int address, int bauRate,int instructionSet) {
            this.modelName = modelName;
            this.address = address;
            this.bauRate = bauRate;
            this.instructionSet=instructionSet;
        }

        /**
         * Convert a String to a rig model, e.g. ICOM IC-705,A4,19200
         * @param s
         */
        public RigName(String s) {
            String[] info=s.split(",");
            if (info.length<4){
                modelName="";
                address=0xA4;
                bauRate=19200;
                instructionSet=0;
                return;
            }
            modelName= info[0].trim();
            address=Integer.parseInt(info[1].trim(),16);
            bauRate=Integer.parseInt(info[2].trim());
            instructionSet=Integer.parseInt(info[3].trim());
        }

        public String getName(){
            if (modelName.equals("")) {
                return GeneralVariables.getStringFromResource(R.string.none);
            }else {
                return modelName;
            }
        }
    }
}
