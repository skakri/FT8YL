package radio.yl3ask.ft8yl.log;

/**
 * Import QSO records
 * @author BGY70Z
 * @date 2023-03-20
 * @date 2025/7/2 BV6LC fix memory leak
 */

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;

import java.lang.ref.WeakReference;


public class ImportSharedLogs {
    private static final String TAG = "ImportSharedLogs";
    //private final Uri uri;
    private String fileContext;
    private final MainViewModel mainViewModel;
    private InputStream logFileStream = null;
    //private final HashMap<Integer,String> errorLines=new HashMap<>();

    public ImportSharedLogs(MainViewModel mainViewModel) throws IOException {
        this.mainViewModel = mainViewModel;
    }

    private boolean loadData(WeakReference<OnShareLogEvents> listenerRef){
        if (logFileStream != null) {
            byte[] bytes = new byte[0];
            try {
                bytes = new byte[logFileStream.available()];
                logFileStream.read(bytes);
                fileContext = new String(bytes);
            } catch (IOException e) {
				OnShareLogEvents listener = listenerRef.get();
                if (listener != null) {
                    listener.onShareFailed(String.format(
                            GeneralVariables.getStringFromResource(R.string.import_share_failed)
                            , e.getMessage()));
					
					
                }
                return false;
            }
            return true;

        } else {
            fileContext = "";
            return false;
        }
    }

    public String getLogBody() {
        String[] temp = fileContext.split("[<][Ee][Oo][Hh][>]");
        if (temp.length > 1) {
            return temp[temp.length - 1];
        } else {
            return "";
        }
    }

    /**
     * Get all records in the log file; each record is a HashMap with the field name (uppercase) as key and the value as value.
     *
     * @return list of records. ArrayList
     */
    public ArrayList<HashMap<String, String>> getLogRecords() {
        String[] temp = getLogBody().split("[<][Ee][Oo][Rr][>]");//split out the raw content of each record
        ArrayList<HashMap<String, String>> records = new ArrayList<>();
        int count = 0;//parse counter
        for (String s : temp) {//split each raw record
            count++;
            if (!s.contains("<")) {
                continue;
            }//no tags, don't split
            try {
                HashMap<String, String> record = new HashMap<>();//create a record
                String[] fields = s.split("<");//split the record into fields

                for (String field : fields) {//split each raw field

                    if (field.length() > 1) {//if it can be split
                        String[] values = field.split(">");//split into field name and value

                        if (values.length > 1) {//if it can be split
                            if (values[0].contains(":")) {//split field name and length: name before the colon, length after
                                String[] ttt = values[0].split(":");
                                if (ttt.length > 1) {
                                    String name = ttt[0];//field name
                                    int valueLen = Integer.parseInt(ttt[1]);//field length
                                    if (valueLen > 0) {
                                        if (values[1].length() < valueLen) {
                                            valueLen = values[1].length() - 1;
                                        }
                                        String value = values[1].substring(0, valueLen);//field value
                                        record.put(name.toUpperCase(), value);//store the field; key must be uppercase
                                    }
                                }

                            }
                        }
                    }
                }
                records.add(record);//store the record
            } catch (Exception e) {
                //errorLines.put(count,s);//keep the bad content.
                //importTask.readErrorCount=errorLines.size();
            }
        }
        return records;
    }

    public void doImport(InputStream logFileStream, OnShareLogEvents onShareLogEvents) {
        this.logFileStream = logFileStream;
        WeakReference<OnShareLogEvents> listenerRef = new WeakReference<>(onShareLogEvents);

        new Thread(() -> {
            try {
                importRecords(listenerRef);
            } finally {
                // However the import ends, close the file and let the next import start.
                try {
                    logFileStream.close();
                } catch (IOException ignored) {
                }
                listenerRef.clear();
                mainViewModel.mutableImportShareRunning.postValue(false);
            }
        }).start();
    }

    private void importRecords(WeakReference<OnShareLogEvents> listenerRef) {
        OnShareLogEvents listener = listenerRef.get();

        // Read the data
        if (listener != null) {
            listener.onPreparing(GeneralVariables.getStringFromResource(R.string.preparing_import_logs));
        }
        if (!loadData(listenerRef)) {
            return;
        }

        int position = 0;
        ArrayList<HashMap<String, String>> recordList = getLogRecords(); // split on the regex [<][Ee][Oo][Rr][>]
        int count = recordList.size();

        if (listener != null) {
            listener.onShareStart(count, String.format(
                    GeneralVariables.getStringFromResource(R.string.total_logs)
                    , count));
        }

        for (HashMap<String, String> record : recordList) {
            position++;
            QSLRecord qslRecord = new QSLRecord(record);

            mainViewModel.databaseOpr.doInsertQSLData(qslRecord, null);

            if (listener != null) {
                if (!listener.onShareProgress(count, position
                        , String.format(GeneralVariables.getStringFromResource(R.string.share_logs_been_read)
                                , position))) {
                    break;
                }
            }
        }

        if (listener != null) {
            listener.afterGet(count, String.format(
                    GeneralVariables.getStringFromResource(R.string.total_logs)
                    , position));
        }
    }
}
