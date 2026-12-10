package radio.yl3ask.ft8yl.callsign;
/**
 * 预处理呼号数据库的文件操作，呼号的来源是CTY.DAT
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
     * 从assets目录中的cty.dat中读出呼号分配国家和地区的列表。呼号字符串中包括多个字符串，以逗号分割，
     * @param context 用于调用getAssets()方法。
     * @return ArrayList<CallsignInfo> 返回CallsignInfo数组列表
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
     * 从InputStream中读出字符串
     * @param inputStream 输入流
     * @param deLimited 每行数据的分隔符。
     * @return String 返回字符串,如果失败，返回null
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
                //Log.d(TAG,ls[i]+"     【【【");
            }
            callsigns.add(ls[i].trim());
        }

        return callsigns;
    }
}
