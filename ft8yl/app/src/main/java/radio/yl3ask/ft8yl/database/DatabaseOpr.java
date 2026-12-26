package radio.yl3ask.ft8yl.database;

import radio.yl3ask.ft8yl.RadioState;

import static radio.yl3ask.ft8yl.database.DatabaseWork.ORDERED;
import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;
/**
 * Database operations. Almost all operations are asynchronous (except HTTP-related ones).
 * The database has gone through several versions, hence onUpgrade.
 * Config is also stored in the database
 *
 * @author BGY70Z
 * @date 2023-03-20
 *
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.AssetManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.EncryptionUtil;
import radio.yl3ask.ft8yl.connector.ConnectMode; //BV6LC
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.log.OnQueryQSLCallsign;
import radio.yl3ask.ft8yl.log.OnQueryQSLRecordCallsign;
import radio.yl3ask.ft8yl.log.QSLCallsignRecord;
import radio.yl3ask.ft8yl.log.QSLRecord;
import radio.yl3ask.ft8yl.log.QSLRecordStr;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.UtcTimer;

import org.jetbrains.annotations.Nullable;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.function.Consumer;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;

public class DatabaseOpr extends SQLiteOpenHelper {
    private static final String TAG = "DatabaseOpr";
    @SuppressLint("StaticFieldLeak")
    private static DatabaseOpr instance;
    private final Context context;
    private SQLiteDatabase db;


    public static synchronized DatabaseOpr getInstance(@Nullable Context context, @Nullable String databaseName) {
        if (instance == null) {
            instance = new DatabaseOpr(context, databaseName, null, 16);
        }
        return instance;
    }

    public DatabaseOpr(@Nullable Context context, @Nullable String name,
                       @androidx.annotation.Nullable SQLiteDatabase.CursorFactory factory, int version) {
        super(context, name, factory, version);
        this.context = context;

        //Open the database; if the database does not exist, onCreate is called to initialize it
        db = this.getWritableDatabase();
    }

    /**
     * Called when the database does not exist yet. Create tables and load the data here
     *
     * @param sqLiteDatabase the database to connect to
     */
    @Override
    public void onCreate(SQLiteDatabase sqLiteDatabase) {
        Log.d(TAG, "Create database.");
        db = sqLiteDatabase;//keep the database handle
        createTables(sqLiteDatabase);//create tables
        //create the QSO log table
        createQSLTable(sqLiteDatabase);

        //create the DXCC tables
        createDxccTables(sqLiteDatabase);

        //create the ITU table
        createItuTables(sqLiteDatabase);

        //create the CQZONE table
        createCqZoneTables(sqLiteDatabase);

        //create the callsign-to-grid table
        createCallsignQTHTables(sqLiteDatabase);

        //create the SWL tables
        createSWLTables(sqLiteDatabase);

        //create indexes
        createIndex(sqLiteDatabase);

    }

    @Override
    public void onUpgrade(SQLiteDatabase sqLiteDatabase, int i, int i1) {
        //create the QSO log table, version 2
        createQSLTable(sqLiteDatabase);

        //create the DXCC tables
        createDxccTables(sqLiteDatabase);

        //create the ITU table
        createItuTables(sqLiteDatabase);

        //create the CQZONE table
        createCqZoneTables(sqLiteDatabase);

        //create the callsign-to-grid table
        createCallsignQTHTables(sqLiteDatabase);

        //create the SWL tables
        createSWLTables(sqLiteDatabase);

        //create indexes
        createIndex(sqLiteDatabase);

        //remove '=' from the DXCC callsign list
        //deleteDxccPrefixEqual(sqLiteDatabase);
    }


    public SQLiteDatabase getDb() {
        return db;
    }

    private void createTables(SQLiteDatabase sqLiteDatabase) {
        try {
            //create the config table
            sqLiteDatabase.execSQL("CREATE TABLE config (KeyName TEXT,Value TEXT,\n" +
                    "id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT)");

            //create the followed-callsigns table; UNIQUE means no duplicates, insert OR IGNORE into
            sqLiteDatabase.execSQL("CREATE TABLE followCallsigns (callsign  TEXT UNIQUE)");

        } catch (Exception e) {
            Log.e(TAG, e.getMessage());
        }
    }

    /**
     * Add a column to a table
     *
     * @param db        database
     * @param tableName table name
     * @param fieldName column name
     * @param sql       column definition
     */
    private void alterTable(SQLiteDatabase db, String tableName, String fieldName, String sql) {
        Cursor cursor = db.rawQuery("select * from sqlite_master where name=? and sql like ?"
                , new String[]{tableName, "%" + fieldName + "%"});
        if (!cursor.moveToNext()) {
            db.execSQL(String.format("ALTER TABLE %s ADD COLUMN %s", tableName, sql));
        }
        cursor.close();
    }

    /**
     * Check whether a table exists
     *
     * @param db        database
     * @param tableName table name
     * @return whether it exists
     */
    private boolean checkTableExists(SQLiteDatabase db, String tableName) {
        Cursor cursor = db.rawQuery("select * from sqlite_master where type = 'table' and name = ?"
                , new String[]{tableName});
        if (cursor.moveToNext()) {
            cursor.close();
            return true;
        }
        return false;
    }

    /**
     * Check whether an index exists
     * @param db
     * @param indexName
     * @return
     */
    private boolean checkIndexExists(SQLiteDatabase db, String indexName) {
        Cursor cursor = db.rawQuery("select * from sqlite_master where type = 'index' and name = ?"
                , new String[]{indexName});
        if (cursor.moveToNext()) {
            cursor.close();
            return true;
        }
        return false;
    }
    private void deleteDxccPrefixEqual(SQLiteDatabase db) {
        db.execSQL("DELETE from dxcc_prefix where prefix LIKE \"=%\"");
    }

    /**
     * Create the QSO log table
     */
    private void createQSLTable(SQLiteDatabase sqLiteDatabase) {
        if (checkTableExists(sqLiteDatabase, "QSLTable")) {
            alterTable(sqLiteDatabase, "QSLTable", "isQSL"
                    , "isQSL INTEGER DEFAULT 0");
            alterTable(sqLiteDatabase, "QSLTable", "isLotW_import"
                    , "isLotW_import INTEGER DEFAULT 0");
            alterTable(sqLiteDatabase, "QSLTable", "isLotW_QSL"
                    , "isLotW_QSL INTEGER DEFAULT 0");

            alterTable(sqLiteDatabase, "QSLTable", "tx_rf_hz", "tx_rf_hz INTEGER");
        } else {
            sqLiteDatabase.execSQL("CREATE TABLE QSLTable (\n" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT,\n" +
                    "isQSL INTEGER DEFAULT 0,\n" +//QSL confirmed
                    "isLotW_import INTEGER DEFAULT 0,\n" +//imported from LoTW
                    "isLotW_QSL INTEGER DEFAULT 0,\n" +


                    "call TEXT,\n" +
                    "gridsquare TEXT,\n" +
                    "mode TEXT,\n" +
                    "rst_sent TEXT,\n" +
                    "rst_rcvd TEXT,\n" +
                    "qso_date TEXT,\n" +
                    "time_on TEXT,\n" +
                    "qso_date_off TEXT,\n" +
                    "time_off TEXT,\n" +
                    "band TEXT,\n" +
                    "tx_rf_hz INTEGER,\n" +
                    "freq TEXT,\n" +
                    "station_callsign TEXT,\n" +
                    "my_gridsquare TEXT,\n" +
                    "comment TEXT)");
        }


        if (checkTableExists(sqLiteDatabase, "QslCallsigns")) {
            alterTable(sqLiteDatabase, "QslCallsigns", "isQSL"
                    , "isQSL INTEGER DEFAULT 0");
            alterTable(sqLiteDatabase, "QslCallsigns", "isLotW_import"
                    , "isLotW_import INTEGER DEFAULT 0");
            alterTable(sqLiteDatabase, "QslCallsigns", "isLotW_QSL"
                    , "isLotW_QSL INTEGER DEFAULT 0");
            alterTable(sqLiteDatabase, "QslCallsigns", "startTime"
                    , "startTime TEXT DEFAULT \"0\"");
        } else {
            sqLiteDatabase.execSQL("CREATE TABLE QslCallsigns (" +
                    "ID INTEGER PRIMARY KEY AUTOINCREMENT,\n" +
                    "isQSL INTEGER DEFAULT 0,\n" +
                    "isLotW_import INTEGER DEFAULT 0,\n" +
                    "isLotW_QSL INTEGER DEFAULT 0,\n" +

                    "callsign TEXT, startTime TEXT," +
                    "finishTime TEXT, mode TEXT," +
                    "grid TEXT,\n" +
                    "band TEXT,band_i INTEGER)");
        }

        if (!checkTableExists(sqLiteDatabase, "Messages")) {
            sqLiteDatabase.execSQL("CREATE TABLE Messages (\n" +
                    "ID INTEGER PRIMARY KEY AUTOINCREMENT,\n" +
                    "I3 INTEGER,\n" +
                    "N3 INTEGER,\n" +
                    "Protocol TEXT,\n" +
                    "UTC INTEGER,\n" +
                    "SNR INTEGER,\n" +
                    "TIME_SEC REAL,\n" +
                    "FREQ INTEGER,\n" +
                    "CALL_TO TEXT,\n" +
                    "CALL_FROM TEXT,\n" +
                    "EXTRAL TEXT,\n" +
                    "REPORT INTEGER,\n" +
                    "BAND INTEGER)");
        }
    }


    /**
     * Create the DXCC tables: dxccList, dxcc_prefix, dxcc_grid
     */
    private void createDxccTables(SQLiteDatabase sqLiteDatabase) {
        if (!checkTableExists(sqLiteDatabase, "dxccList")) {
            sqLiteDatabase.execSQL("CREATE TABLE dxccList (\n" +
                    "id INTEGER ," +
                    "\tdxcc INTEGER,\n" +
                    "\tcc TEXT,\n" +
                    "\tccc TEXT,\n" +
                    "\tname TEXT,\n" +
                    "\tcontinent TEXT,\n" +
                    "\tituzone TEXT,\n" +
                    "\tcqzone TEXT,\n" +
                    "\ttimezone INTEGER,\n" +
                    "\tccode INTEGER,\n" +
                    "\taname TEXT,\n" +
                    "\tpp TEXT,\n" +
                    "\tlat REAL,\n" +
                    "\tlon REAL\n" +
                    ");");

            sqLiteDatabase.execSQL("CREATE TABLE dxcc_prefix (\n" +
                    "\tdxcc INTEGER,\n" +
                    "\tprefix TEXT\n" +
                    ");");

            sqLiteDatabase.execSQL("CREATE TABLE dxcc_grid (\n" +
                    "\tdxcc INTEGER,\n" +
                    "\tgrid TEXT\n" +
                    ");");


            //import the DXCC mapping data into the database
            ORDERED.execute(() -> {
                ArrayList<DxccObject> entries = loadDxccDataFromFile();
                inTransaction(sqLiteDatabase, () -> {
                    for (DxccObject entry : entries) entry.insertToDb(sqLiteDatabase);
                });
            });
        }

    }

    /**
     * Import the ITU zone mapping into the database
     *
     * @param sqLiteDatabase database
     */
    private void createItuTables(SQLiteDatabase sqLiteDatabase) {
        if (!checkTableExists(sqLiteDatabase, "ituList")) {
            sqLiteDatabase.execSQL("CREATE TABLE ituList (itu INTEGER,grid TEXT)");
            ORDERED.execute(() -> inTransaction(sqLiteDatabase, () -> loadItuDataFromFile(sqLiteDatabase)));
        }
    }

    private void createCqZoneTables(SQLiteDatabase sqLiteDatabase) {
        if (!checkTableExists(sqLiteDatabase, "cqzoneList")) {
            sqLiteDatabase.execSQL("CREATE TABLE cqzoneList (cqzone INTEGER,grid TEXT)");
            ORDERED.execute(() -> inTransaction(sqLiteDatabase, () -> loadICqZoneDataFromFile(sqLiteDatabase)));
        }
    }

    /**
     * Create the callsign-to-grid table
     *
     * @param sqLiteDatabase db
     */
    private void createCallsignQTHTables(SQLiteDatabase sqLiteDatabase) {
        if (!checkTableExists(sqLiteDatabase, "CallsignQTH")) {
            sqLiteDatabase.execSQL("CREATE TABLE CallsignQTH(callsign text, grid text" +
                    ",updateTime Int ,PRIMARY KEY(callsign))");
        }
    }

    private void createSWLTables(SQLiteDatabase sqLiteDatabase) {
        //Log.e(TAG,"upgrade database.");
        if (!checkTableExists(sqLiteDatabase, "SWLMessages")) {
            sqLiteDatabase.execSQL("CREATE TABLE SWLMessages (\n" +
                    "\tID INTEGER PRIMARY KEY AUTOINCREMENT,\n" +
                    "\tI3 INTEGER,\n" +
                    "\tN3 INTEGER,\n" +
                    "\tProtocol TEXT,\n" +
                    "\tUTC TEXT,\n" +
                    "\tSNR INTEGER,\n" +
                    "\tTIME_SEC REAL,\n" +
                    "\tFREQ INTEGER,\n" +
                    "\tCALL_TO TEXT,\n" +
                    "\tCALL_FROM TEXT,\n" +
                    "\tEXTRAL TEXT,\n" +
                    "\tREPORT INTEGER,\n" +
                    "\tBAND INTEGER\n" +
                    ")");
            sqLiteDatabase.execSQL("CREATE INDEX SWLMessages_CALL_TO_IDX " +
                    "ON SWLMessages (CALL_TO,CALL_FROM)");
            sqLiteDatabase.execSQL("CREATE INDEX SWLMessages_UTC_IDX ON SWLMessages (UTC)");
        }

        if (!checkTableExists(sqLiteDatabase, "SWLQSOTable")) {
            sqLiteDatabase.execSQL("CREATE TABLE SWLQSOTable (\n" +
                    "\tid INTEGER PRIMARY KEY AUTOINCREMENT,\n" +
                    "\t\"call\" TEXT,\n" +
                    "\tgridsquare TEXT,\n" +
                    "\tmode TEXT,\n" +
                    "\trst_sent TEXT,\n" +
                    "\trst_rcvd TEXT,\n" +
                    "\tqso_date TEXT,\n" +
                    "\ttime_on TEXT,\n" +
                    "\tqso_date_off TEXT,\n" +
                    "\ttime_off TEXT,\n" +
                    "\tband TEXT,\n" +
                    "\tfreq TEXT,\n" +
                    "\tstation_callsign TEXT,\n" +
                    "\tmy_gridsquare TEXT,\n" +
                    "\toperator TEXT,\n" +
                    "\tcomment TEXT)");
        }else {
            alterTable(sqLiteDatabase, "SWLQSOTable", "operator"
                    , "operator TEXT");
        }
    }


    /**
     * Create indexes to speed up imports
     * @param sqLiteDatabase database
     */
    private void createIndex(SQLiteDatabase sqLiteDatabase) {
        if (!checkIndexExists(sqLiteDatabase, "QslCallsigns_callsign_IDX")) {
            sqLiteDatabase.execSQL("CREATE INDEX QslCallsigns_callsign_IDX ON QslCallsigns (callsign,startTime,finishTime,mode)");
        }
        if (!checkIndexExists(sqLiteDatabase, "QSLTable_call_IDX")) {
            sqLiteDatabase.execSQL("CREATE INDEX QSLTable_call_IDX ON QSLTable (\"call\",qso_date,time_on,mode)");
        }
    }


    public void loadItuDataFromFile(SQLiteDatabase db) {
        AssetManager assetManager = context.getAssets();
        InputStream inputStream;
        db.execSQL("delete from ituList");

        String insertSQL = "INSERT INTO ituList (itu,grid)" +
                "VALUES(?,?)";
        try {
            inputStream = assetManager.open("ituzone.json");
            byte[] bytes = new byte[inputStream.available()];
            inputStream.read(bytes);
            JSONObject jsonObject = new JSONObject(new String(bytes));
            JSONArray array = jsonObject.names();
            for (int i = 0; i < array.length(); i++) {
                JSONObject ituObject = new JSONObject(jsonObject.getString(array.getString(i)));
                JSONArray mh = ituObject.getJSONArray("mh");
                for (int j = 0; j < mh.length(); j++) {
                    db.execSQL(insertSQL, new Object[]{array.getString(i), mh.getString(j)});
                }
            }
            inputStream.close();
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("Cannot load zone data", e);
        }
    }

    public void loadICqZoneDataFromFile(SQLiteDatabase db) {
        AssetManager assetManager = context.getAssets();
        InputStream inputStream;
        db.execSQL("delete from cqzoneList");
        String insertSQL = "INSERT INTO cqzoneList (cqzone,grid)" +
                "VALUES(?,?)";
        try {
            inputStream = assetManager.open("cqzone.json");
            byte[] bytes = new byte[inputStream.available()];
            inputStream.read(bytes);
            JSONObject jsonObject = new JSONObject(new String(bytes));
            JSONArray array = jsonObject.names();
            for (int i = 0; i < array.length(); i++) {
                JSONObject ituObject = new JSONObject(jsonObject.getString(array.getString(i)));
                JSONArray mh = ituObject.getJSONArray("mh");
                for (int j = 0; j < mh.length(); j++) {
                    db.execSQL(insertSQL, new Object[]{array.getString(i), mh.getString(j)});
                }
            }
            inputStream.close();
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("Cannot load zone data", e);
        }
    }


    public ArrayList<DxccObject> loadDxccDataFromFile() {
        AssetManager assetManager = context.getAssets();
        InputStream inputStream;
        ArrayList<DxccObject> dxccObjects = new ArrayList<>();
        try {
            inputStream = assetManager.open("dxcc_list.json");
            byte[] bytes = new byte[inputStream.available()];
            inputStream.read(bytes);
            JSONObject jsonObject = new JSONObject(new String(bytes));
            JSONArray array = jsonObject.names();

            for (int i = 0; i < array.length(); i++) {
                if (array.getString(i).equals("-1")) continue;
                JSONObject dxccObject = new JSONObject(jsonObject.getString(array.getString(i)));
                DxccObject dxcc = new DxccObject();
                dxcc.id = Integer.parseInt(array.getString(i));
                dxcc.dxcc = dxccObject.getInt("dxcc");
                dxcc.cc = dxccObject.getString("cc");
                dxcc.ccc = dxccObject.getString("ccc");
                dxcc.name = dxccObject.getString("name");
                dxcc.continent = dxccObject.getString("continent");
                dxcc.ituZone = dxccObject.getString("ituzone")
                        .replace("[", "")
                        .replace("]", "")
                        .replace("\"", "");
                dxcc.cqZone = dxccObject.getString("cqzone")
                        .replace("[", "")
                        .replace("]", "")
                        .replace("\"", "");
                dxcc.timeZone = dxccObject.getInt("timezone");
                dxcc.cCode = dxccObject.getInt("ccode");
                dxcc.aName = dxccObject.getString("aname");
                dxcc.pp = dxccObject.getString("pp");
                dxcc.lat = dxccObject.getDouble("lat");
                dxcc.lon = dxccObject.getDouble("lon");

                JSONArray mh = dxccObject.getJSONArray("mh");
                for (int j = 0; j < mh.length(); j++) {
                    dxcc.grid.add(mh.getString(j));
                }
                JSONArray prefix = dxccObject.getJSONArray("prefix");
                for (int j = 0; j < prefix.length(); j++) {
                    dxcc.prefix.add(prefix.getString(j));
                }
                dxccObjects.add(dxcc);
                //Log.e(TAG, "loadDataFromFile: id:" + dxcc.id + " dxcc:" + dxcc.dxcc);
            }

            inputStream.close();
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("Cannot load zone data", e);
        }
        return dxccObjects;
    }


    /**
     * Write a callsign-to-grid mapping into the table
     *
     * @param callsign callsign
     * @param grid     grid
     */
    public void addCallsignQTH(String callsign, String grid) {
        if (grid.trim().length() < 4) return;
        ORDERED.execute(() -> db.execSQL(
                "INSERT OR REPLACE INTO CallsignQTH (callsign,grid,updateTime) VALUES (Upper(?),?,?)",
                new Object[]{callsign, grid, System.currentTimeMillis()}));
    }

    /** Grid tracker requests this on main. Both callbacks run there. */
    public DatabaseWork.Request getConfigByKey(String key, OnAfterQueryConfig callback) {
        callback.doOnBeforeQueryConfig(key);
        return ORDERED.query(signal -> {
            try (Cursor cursor = db.rawQuery("SELECT Value FROM config WHERE KeyName=?",
                    new String[]{key}, signal)) {
                return cursor.moveToFirst() ? cursor.getString(0) : "";
            }
        }, value -> callback.doOnAfterQueryConfig(key, value), DatabaseWork::report);
    }

    public void writeConfig(String key, String value, OnAfterWriteConfig callback) {
        if (callback == null) {
            ORDERED.execute(() -> writeConfigRow(db, key, value));
            return;
        }
        ORDERED.query(signal -> {
            writeConfigRow(db, key, value);
            return true;
        }, callback::doOnAfterWriteConfig, error -> {
            Log.e(TAG, "Cannot write config " + key, error);
            callback.doOnAfterWriteConfig(false);
        });
    }

    static void writeConfigRow(SQLiteDatabase db, String key, String value) {
        inTransaction(db, () -> {
            db.execSQL("DELETE FROM config WHERE KeyName=?", new String[]{key});
            db.execSQL("INSERT INTO config (KeyName,Value) VALUES (?,?)", new String[]{key, value});
        });
    }

    private static void inTransaction(SQLiteDatabase db, Runnable action) {
        db.beginTransaction();
        try {
            action.run();
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void writeMessage(ArrayList<Ft8Message> messages) {
        ArrayList<Ft8Message> batch = new ArrayList<>(messages);
        ORDERED.execute(() -> inTransaction(db, () -> {
            String sql = "INSERT INTO SWLMessages(I3,N3,Protocol,UTC,SNR,TIME_SEC,FREQ,CALL_FROM" +
                    ",CALL_TO,EXTRAL,REPORT,BAND)\n" +
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)";
            for (Ft8Message message : batch) {
                db.execSQL(sql, new Object[]{message.i3, message.n3, "FT8"
                        ,UtcTimer.getDatetimeYYYYMMDD_HHMMSS(message.utcTime)
                        , message.snr, message.time_sec, Math.round(message.freq_hz)
                        , message.callsignFrom, message.callsignTo, message.extraInfo
                        , message.report, message.band});

            }
        }));
    }

    public void addFollowCallsign(String callsign) {
        ORDERED.execute(() -> db.execSQL("INSERT OR IGNORE INTO followCallsigns (callsign) VALUES (?)",
                new String[]{callsign}));
    }

    public void clearFollowCallsigns() {
        ORDERED.execute(() -> db.delete("followCallsigns", null, null));
    }

    public void clearLogCacheData() {
        ORDERED.execute(() -> db.delete("SWLMessages", null, null));
    }

    public void clearSWLQsoData() {
        ORDERED.execute(() -> db.delete("SWLQSOTable", null, null));
    }

    public void addQSL_Callsign(QSLRecord record) {
        ORDERED.execute(() -> doInsertQSLData(record, null));
    }

    public void addSWL_QSO(QSLRecord qslRecord) {
        ORDERED.execute(() -> inTransaction(db, () -> {
            String querySQL;
            //delete previous duplicate records
            querySQL = "DELETE FROM  SWLQSOTable where ([call]=?) and (station_callsign=?) and (qso_date=?) and(time_on=?) and (freq=?)";
            db.execSQL(querySQL, new String[]{
                             qslRecord.getToCallsign()
                            , qslRecord.getMyCallsign()
                            , qslRecord.getQso_date()
                            , qslRecord.getTime_on()
                            , BaseRigOperation.getFrequencyFloat(qslRecord.getBandFreq())
                    });
            //add the record
            querySQL = "INSERT INTO SWLQSOTable([call], gridsquare, mode, rst_sent, rst_rcvd, qso_date, " +
                    "time_on, qso_date_off, time_off, band, freq, station_callsign, my_gridsquare,operator,comment)\n" +
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

            db.execSQL(querySQL, new String[]{qslRecord.getToCallsign()
                    , qslRecord.getToMaidenGrid()
                    , qslRecord.getMode()
                    , String.valueOf(qslRecord.getSendReport())
                    , String.valueOf(qslRecord.getReceivedReport())
                    , qslRecord.getQso_date()
                    , qslRecord.getTime_on()

                    , qslRecord.getQso_date_off()
                    , qslRecord.getTime_off()
                    , qslRecord.getBandLength()//band (wavelength)//RigOperationConstant.getMeterFromFreq(qslRecord.getBandFreq())
                    , BaseRigOperation.getFrequencyFloat(qslRecord.getBandFreq())
                    , qslRecord.getMyCallsign()
                    , qslRecord.getMyMaidenGrid()
                    , preferences().myCallsign//my callsign, not both sides' callsigns
                    , qslRecord.getComment()});
        }));
    }

    public void getAllQSLCallsigns() {
        ORDERED.execute(() -> GetAllQSLCallsign.get(db));
    }

    public void deleteQSLByID(int id) {
        ORDERED.execute(() -> db.delete("QSLTable", "id=?", new String[]{String.valueOf(id)}));
    }

    public void setQSLTableIsQSL(boolean isQSL, int id) {
        ORDERED.execute(() -> db.execSQL("UPDATE QSLTable SET isQSL=? WHERE id=?",
                new Object[]{isQSL ? "1" : "0", id}));
    }

    public void getCallsignQTH(String callsign) {
        // Preserve read-after-write ordering with addCallsignQTH. Drop speculative
        // cache fills first when the queue is busy so log and config writes have room.
        if (ORDERED.hasLookupBacklog()) return;
        ORDERED.execute(() -> {
            try (Cursor cursor = db.rawQuery("SELECT grid FROM CallsignQTH WHERE callsign=?", new String[]{callsign})) {
                if (cursor.moveToFirst()) GeneralVariables.cacheMissingGrid(callsign, cursor.getString(0));
            }
        }, error -> Log.w(TAG, "Grid lookup unavailable", error));
    }

    @SuppressLint("Range")
    public void loadCallsignMapGrid() {
        ORDERED.execute(() -> {
            String querySQL = "select DISTINCT callsign,grid from QslCallsigns qc \n" +
                    "where LENGTH(grid)>3\n" +
                    "order by ID ";
            try (Cursor cursor = db.rawQuery(querySQL, null)) {
                while (cursor.moveToNext()) {
                    GeneralVariables.addCallsignAndGrid(cursor.getString(cursor.getColumnIndex("callsign"))
                            , cursor.getString(cursor.getColumnIndex("grid")));

                }
            }
        });
    }

    public interface OnGetQsoGrids {
        void onAfterQuery(HashMap<String, Boolean> grids);
    }

    @SuppressLint({"Range", "DefaultLocale"})
    public DatabaseWork.Request getMessageLogTotal(OnAfterQueryFollowCallsigns callback) {
        return ORDERED.query(signal -> {
            ArrayList<String> callsigns = new ArrayList<>();
            String querySQL = "SELECT BAND ,count(*) as c from SWLMessages m group by BAND order by BAND ";
            try (Cursor cursor = db.rawQuery(querySQL, new String[]{}, signal)) {
                callsigns.add(GeneralVariables.getStringFromResource(R.string.band_total));
                callsigns.add("---------------------------------------");
                int sum = 0;
                while (cursor.moveToNext()) {
                    long s = cursor.getLong(cursor.getColumnIndex("BAND")); //get the band
                    int total = cursor.getInt(cursor.getColumnIndex("c")); //get the count
                    callsigns.add(String.format("%.3fMHz \t %d", s / 1000000f, total));
                    sum = sum + total;
                }
                callsigns.add(String.format("-----------Total %d -----------", sum));
            }
            return callsigns;
        }, callback::doOnAfterQueryFollowCallsigns, DatabaseWork::report);
    }

    @SuppressLint({"Range", "DefaultLocale"})
    public DatabaseWork.Request getSWLQsoLogTotal(OnAfterQueryFollowCallsigns callback) {
        return ORDERED.query(signal -> {
            ArrayList<String> callsigns = new ArrayList<>();
            String querySQL = "select count(*) as c,substr(qso_date_off,1,6) as t \n" +
                    "from SWLQSOTable s\n" +
                    "group by substr(qso_date_off,1,6)";
            try (Cursor cursor = db.rawQuery(querySQL, new String[]{}, signal)) {
                //callsigns.add(GeneralVariables.getStringFromResource(R.string.band_total));
                callsigns.add("---------------------------------------");
                int sum = 0;
                while (cursor.moveToNext()) {
                    String date = cursor.getString(cursor.getColumnIndex("t")); //get the date
                    int total = cursor.getInt(cursor.getColumnIndex("c")); //get the count
                    callsigns.add(String.format("%s \t %d ", date, total));
                    sum = sum + total;
                }
                callsigns.add(String.format("-----------Total %d -----------", sum));
            }
            return callsigns;
        }, callback::doOnAfterQueryFollowCallsigns, DatabaseWork::report);
    }

    @SuppressLint({"Range", "DefaultLocale"})
    public DatabaseWork.Request getFollowCallsigns(OnAfterQueryFollowCallsigns callback) {
        return ORDERED.query(signal -> {
            ArrayList<String> callsigns = new ArrayList<>();
            String querySQL = "select callsign from followCallsigns";
            try (Cursor cursor = db.rawQuery(querySQL, new String[]{}, signal)) {
                while (cursor.moveToNext()) {
                    @SuppressLint("Range")
                    String s = cursor.getString(cursor.getColumnIndex("callsign")); //get the first column (index starts at 0)
                    if (s != null) {
                        callsigns.add(s);
                    }
                }
            }
            return callsigns;
        }, callback::doOnAfterQueryFollowCallsigns, DatabaseWork::report);
    }

    @SuppressLint({"Range", "DefaultLocale"})
    public DatabaseWork.Request getQsoGridQuery(OnGetQsoGrids callback) {
        return ORDERED.query(signal -> {
            HashMap<String, Boolean> grids = new HashMap<>();
            String querySQL = "select qc.gridsquare ,count(*) as cc,SUM(isQSL)+SUM(isLotW_QSL)as isQSL\n" +
                    "from QSLTable  qc\n" +
                    "WHERE LENGTH (qc.gridsquare)>2 \n" +
                    "group by qc.gridsquare\n" +
                    "ORDER by SUM(isQSL)+SUM(isLotW_QSL) desc";
            try (Cursor cursor = db.rawQuery(querySQL, null, signal)) {
                while (cursor.moveToNext()) {
                    grids.put(cursor.getString(cursor.getColumnIndex("gridsquare"))
                            , cursor.getInt(cursor.getColumnIndex("isQSL")) != 0);

                }
            }
            return grids;
        }, callback::onAfterQuery, DatabaseWork::report);
    }

    @SuppressLint({"Range", "DefaultLocale"})
    public DatabaseWork.Request getQSLRecordByCallsign(boolean showAll, int offset, String callsign, int filter,
            OnQueryQSLRecordCallsign callback, Consumer<RuntimeException> failure) {
        return ORDERED.query(signal -> {
            ArrayList<QSLRecordStr> records = new ArrayList<>();
            String limitStr="";
            if (!showAll){
                limitStr="limit "+LOG_PAGE+" offset "+offset;
            }
            String querySQL = "select * from QSLTable q where (q.[call] like ?) \n" +
                    logFilter(filter) +
                    " ORDER BY qso_date DESC, time_off DESC, id DESC\n"+
                    //" order by ID desc\n"+
                    limitStr;
            try (Cursor cursor = db.rawQuery(querySQL, new String[]{"%" + callsign + "%"}, signal)) {
                while (cursor.moveToNext()) {
                    QSLRecordStr record = new QSLRecordStr();
                    record.id = cursor.getInt(cursor.getColumnIndex("id"));
                    record.setCall(cursor.getString(cursor.getColumnIndex("call")));
                    record.isQSL = cursor.getInt(cursor.getColumnIndex("isQSL")) == 1;
                    record.isLotW_import = cursor.getInt(cursor.getColumnIndex("isLotW_import")) == 1;
                    record.isLotW_QSL = cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1;
                    record.setGridsquare(cursor.getString(cursor.getColumnIndex("gridsquare")));
                    record.setMode(cursor.getString(cursor.getColumnIndex("mode")));
                    record.setRst_sent(cursor.getString(cursor.getColumnIndex("rst_sent")));
                    record.setRst_rcvd(cursor.getString(cursor.getColumnIndex("rst_rcvd")));
                    record.setTime_on(String.format("%s-%s"
                            , cursor.getString(cursor.getColumnIndex("qso_date"))
                            , cursor.getString(cursor.getColumnIndex("time_on"))));

                    record.setTime_off(String.format("%s-%s"
                            , cursor.getString(cursor.getColumnIndex("qso_date_off"))
                            , cursor.getString(cursor.getColumnIndex("time_off"))));
                    record.setBand(cursor.getString(cursor.getColumnIndex("band")));//band (wavelength)
                    record.setFreq(cursor.getString(cursor.getColumnIndex("freq")));//frequency
                    record.setStation_callsign(cursor.getString(cursor.getColumnIndex("station_callsign")));
                    record.setMy_gridsquare(cursor.getString(cursor.getColumnIndex("my_gridsquare")));
                    record.setComment(cursor.getString(cursor.getColumnIndex("comment")));
                    records.add(record);
                }
            }
            return records;
        }, callback::afterQuery, failure);
    }

    /** Log rows read at once. */
    public static final int LOG_PAGE = 300;

    /** The confirmed (1) or unconfirmed (2) contacts of QSLTable q, or all of them. */
    private static String logFilter(int filter) {
        if (filter == 1) return "and((q.isQSL =1)or(q.isLotW_QSL =1))\n";
        if (filter == 2) return "and((q.isQSL =0)and(q.isLotW_QSL =0))\n";
        return "";
    }

    /** The size of the whole log, then the contacts and the different callsigns that match. */
    public DatabaseWork.Request countLog(String callsign, int filter, Consumer<int[]> callback,
            Consumer<RuntimeException> failure) {
        return ORDERED.query(signal -> countLog(db, callsign, filter, signal), callback, failure);
    }

    static int[] countLog(SQLiteDatabase db, String callsign, int filter, android.os.CancellationSignal signal) {
        String[] like = {"%" + callsign + "%"};
        return new int[]{
                count(db, "select count(*) from QSLTable", null, signal),
                count(db, "select count(*) from QSLTable q where (q.[call] like ?)\n" + logFilter(filter), like, signal),
                count(db, "select count(distinct q.[call]) from QSLTable q where (q.[call] like ?)\n" + logFilter(filter), like, signal)};
    }

    private static int count(SQLiteDatabase db, String sql, String[] args, android.os.CancellationSignal signal) {
        try (Cursor cursor = db.rawQuery(sql, args, signal)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    @SuppressLint({"Range", "DefaultLocale"})
    public DatabaseWork.Request getQSLCallsignsByCallsign(boolean showAll, int offset, String callsign, int filter,
            OnQueryQSLCallsign callback, Consumer<RuntimeException> failure) {
        return ORDERED.query(signal -> {
            ArrayList<QSLCallsignRecord> records = new ArrayList<>();
            String limitStr="";
            if (!showAll){
                limitStr="limit "+LOG_PAGE+" offset "+offset;
            }
            String querySQL = "select q.[call] as callsign ,q.gridsquare as grid" +
                    ",q.band as band \n" +
                    ",q.qso_date||'-'||max(q.time_on) as last_time ,q.mode ,q.isQSL,q.isLotW_QSL\n" +
                    "from QSLTable q inner join QSLTable q2 ON q.id =q2.id \n" +
                    "where (q.[call] like ?)\n" +
                    logFilter(filter) +
                    "group by q.[call] ,q.gridsquare,q.freq ,q.qso_date,q.band\n" +
                    ",q.mode,q.isQSL,q.isLotW_QSL\n" +
                    "HAVING q.qso_date =MAX(q2.qso_date) \n" +
                    "order by last_time desc, max(q.id) desc\n"+
                    limitStr;


            try (Cursor cursor = db.rawQuery(querySQL, new String[]{"%" + callsign + "%"}, signal)) {
                while (cursor.moveToNext()) {
                    QSLCallsignRecord record = new QSLCallsignRecord();
                    record.setCallsign(cursor.getString(cursor.getColumnIndex("callsign")));
                    record.isQSL = cursor.getInt(cursor.getColumnIndex("isQSL")) == 1;
                    record.isLotW_QSL = cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1;
                    record.setLastTime(cursor.getString(cursor.getColumnIndex("last_time")));
                    record.setMode(cursor.getString(cursor.getColumnIndex("mode")));
                    record.setGrid(cursor.getString(cursor.getColumnIndex("grid")));
                    record.setBand(cursor.getString(cursor.getColumnIndex("band")));
                    records.add(record);
                }
            }
            return records;
        }, callback::afterQuery, failure);
    }

    /** Startup performs the GPS lookup on the database worker before posting readiness to main. */
    @SuppressLint("Range")
    public void getAllConfigParameter(RadioState.Writer writer, Runnable loaded, Consumer<RuntimeException> failed) {
        ORDERED.execute(() -> {
            RadioState initial = RadioState.current();
            long savedBand = initial.band;
            boolean savedFt4 = initial.isFT4;
            String querySQL = "select keyName,Value from config ";
            try (Cursor cursor = db.rawQuery(querySQL, null)) {
                while (cursor.moveToNext()) {
                    @SuppressLint("Range")
                    //String result = "";
                    String result = cursor.getString(cursor.getColumnIndex("Value"));
                    String name = cursor.getString(cursor.getColumnIndex("KeyName"));

                    if (name.equalsIgnoreCase("callsign")) {
                        String callsign = result == null ? "" : result;

                        int[] hashes;
                        if (callsign.length() > 0) {
                            hashes = Ft8DecodedMessage.computeHashes(callsign);

                            Ft8Message.hashList.addHash(hashes[0], callsign);
                            Ft8Message.hashList.addHash(hashes[1], callsign);
                            Ft8Message.hashList.addHash(hashes[2], callsign);


                            if (callsign.contains("/")) {
                                String shortCallsign = GeneralVariables.getShortCallsign(callsign);

                                hashes = Ft8DecodedMessage.computeHashes(callsign);

                                Ft8Message.hashList.addHash(hashes[0], shortCallsign);
                                Ft8Message.hashList.addHash(hashes[1], shortCallsign);
                                Ft8Message.hashList.addHash(hashes[2], shortCallsign);
                            }
                        }
                    }
                    if (name.equalsIgnoreCase("wavelogApiKey") || name.equalsIgnoreCase("qrzApiKey")) {
                        try { result = EncryptionUtil.decryptPassword(result, context); }
                        catch (Exception e) { result = ""; }
                    }
                    if (settings().load(name, result == null ? "" : result)) continue;
                    if (name.equalsIgnoreCase("freq")) {
                        float freq = 1000;
                        try {
                            freq = Float.parseFloat(result);
                        } catch (Exception e) {
                            Log.e(TAG, "Invalid saved frequency", e);
                        }
                        GeneralVariables.setBaseFrequency(freq);
                    }
                    if (name.equalsIgnoreCase("bandFreq")) {
                        savedBand = result.equals("") ? 14074000 : Long.parseLong(result);
                    }
                    if (name.equalsIgnoreCase("excludedCallsigns")) {//excluded callsigns
                        GeneralVariables.addExcludedCallsigns(result);
                    }
                    if (name.equalsIgnoreCase("ft4ft8Mode")) {//FT4 or FT8 mode
                        savedFt4 = Integer.parseInt(result) == 0;
                    }
                    if (name.equalsIgnoreCase("qsoCnt")) { // load QSO count
                        GeneralVariables.qsoCnt = result.equals("") ? 0 : Integer.parseInt(result);
                    }
                    if (name.equalsIgnoreCase("webPin")) {
                        GeneralVariables.webPin = result;
                    }


                }
            }

            // "model" is a list position, so restore by name. The listed model, not the saved
            // instruction, decides the network route: a model no longer listed has none.
            RigNameList rigs = RigNameList.getInstance(context);
            int model = rigs.getIndexByName(preferences().rigName);
            settings().resolveRig(model, rigs.getRigNameByIndex(model).instructionSet);

            if (!GeneralVariables.webPin.matches("\\d{6}")) {
                String pin = String.format(java.util.Locale.ROOT, "%06d", new java.security.SecureRandom().nextInt(1000000));
                writeConfigRow(db, "webPin", pin);
                GeneralVariables.webPin = pin;
            }

            writer.restore(savedBand, savedFt4);
            if (!writer.active()) return;
            GetAllQSLCallsign.get(db);//load all worked (QSL) callsigns
            loaded.run();
        }, failed);
    }

    /**
     * Generate ADIF text
     * @param cursor cursor
     * @param isSWL whether in SWL mode
     * @return ADIF text
     */
    @SuppressLint({"Range", "DefaultLocale"})
    public String downQSLTable(Cursor cursor, boolean isSWL) {
        StringBuilder logStr = new StringBuilder();

        logStr.append(GeneralVariables.adifHeader());
        cursor.moveToPosition(-1);
        while (cursor.moveToNext()) {
            logStr.append(String.format("<call:%d>%s "
                    , cursor.getString(cursor.getColumnIndex("call")).length()
                    , cursor.getString(cursor.getColumnIndex("call"))));
            if (!isSWL) {
                if (cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1) {
                    logStr.append("<QSL_RCVD:1>Y ");
                } else {
                    logStr.append("<QSL_RCVD:1>N ");
                }
                if (cursor.getInt(cursor.getColumnIndex("isQSL")) == 1) {
                    logStr.append("<QSL_MANUAL:1>Y ");
                } else {
                    logStr.append("<QSL_MANUAL:1>N ");
                }
            } else {
                logStr.append("<swl:1>Y ");
            }

            if (cursor.getString(cursor.getColumnIndex("gridsquare")) != null) {
                logStr.append(String.format("<gridsquare:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("gridsquare")).length()
                        , cursor.getString(cursor.getColumnIndex("gridsquare"))));
            }

            if (cursor.getString(cursor.getColumnIndex("mode")) != null) {
                logStr.append(String.format("<mode:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("mode")).length()
                        , cursor.getString(cursor.getColumnIndex("mode"))));
            }

            if (cursor.getString(cursor.getColumnIndex("rst_sent")) != null) {
                logStr.append(String.format("<rst_sent:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("rst_sent")).length()
                        , cursor.getString(cursor.getColumnIndex("rst_sent"))));
            }

            if (cursor.getString(cursor.getColumnIndex("rst_rcvd")) != null) {
                logStr.append(String.format("<rst_rcvd:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("rst_rcvd")).length()
                        , cursor.getString(cursor.getColumnIndex("rst_rcvd"))));
            }

            if (cursor.getString(cursor.getColumnIndex("qso_date")) != null) {
                logStr.append(String.format("<qso_date:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("qso_date")).length()
                        , cursor.getString(cursor.getColumnIndex("qso_date"))));
            }

            if (cursor.getString(cursor.getColumnIndex("time_on")) != null) {
                logStr.append(String.format("<time_on:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("time_on")).length()
                        , cursor.getString(cursor.getColumnIndex("time_on"))));
            }

            if (cursor.getString(cursor.getColumnIndex("qso_date_off")) != null) {
                logStr.append(String.format("<qso_date_off:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("qso_date_off")).length()
                        , cursor.getString(cursor.getColumnIndex("qso_date_off"))));
            }

            if (cursor.getString(cursor.getColumnIndex("time_off")) != null) {
                logStr.append(String.format("<time_off:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("time_off")).length()
                        , cursor.getString(cursor.getColumnIndex("time_off"))));
            }

            if (cursor.getString(cursor.getColumnIndex("band")) != null) {
                logStr.append(String.format("<band:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("band")).length()
                        , cursor.getString(cursor.getColumnIndex("band"))));
            }

            if (cursor.getString(cursor.getColumnIndex("freq")) != null) {
                logStr.append(String.format("<freq:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("freq")).length()
                        , cursor.getString(cursor.getColumnIndex("freq"))));
            }

            if (cursor.getString(cursor.getColumnIndex("station_callsign")) != null) {
                logStr.append(String.format("<station_callsign:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("station_callsign")).length()
                        , cursor.getString(cursor.getColumnIndex("station_callsign"))));
            }

            if (cursor.getString(cursor.getColumnIndex("my_gridsquare")) != null) {
                logStr.append(String.format("<my_gridsquare:%d>%s "
                        , cursor.getString(cursor.getColumnIndex("my_gridsquare")).length()
                        , cursor.getString(cursor.getColumnIndex("my_gridsquare"))));
            }

            if (cursor.getColumnIndex("operator") != -1) {
                if (cursor.getString(cursor.getColumnIndex("operator")) != null) {
                    logStr.append(String.format("<operator:%d>%s "
                            , cursor.getString(cursor.getColumnIndex("operator")).length()
                            , cursor.getString(cursor.getColumnIndex("operator"))));
                }
            }

            String comment = cursor.getString(cursor.getColumnIndex("comment"));

            //<comment:15>Distance: 99 km <eor>
            //when writing to the database, " km" must be appended
            logStr.append(String.format("<comment:%d>%s <eor>\n"
                    , comment.length()
                    , comment));
        }

        cursor.close();
        return logStr.toString();
    }



    /**
     * List the DXCC entities already worked
     */
    @SuppressLint("Range")
    public void getQslDxccToMap() {
        ORDERED.execute(new Runnable() {
            @Override
            public void run() {
                String querySQL;
                Cursor cursor;
                Log.d(TAG, "run: importing zones...");

                //load worked DXCC entities
                querySQL = "SELECT DISTINCT dl.pp FROM   dxcc_grid dg\n" +
                        "inner join  QSLTable q\n" +
                        "on  dg.grid =UPPER(SUBSTR(q.gridsquare,1,4))  LEFT JOIN dxccList dl on dg.dxcc =dl.dxcc";
                cursor = db.rawQuery(querySQL, null);
                while (cursor.moveToNext()) {
                    GeneralVariables.addDxcc(cursor.getString(cursor.getColumnIndex("pp")));
                }
                cursor.close();

                //load worked CQ zones
                querySQL = "SELECT DISTINCT  cl.cqzone  as cq FROM   cqzoneList cl\n" +
                        "inner join  QSLTable q\n" +
                        "on  cl.grid =UPPER(SUBSTR(q.gridsquare,1,4)) ";
                cursor = db.rawQuery(querySQL, null);
                while (cursor.moveToNext()) {
                    GeneralVariables.addCqZone(cursor.getInt(cursor.getColumnIndex("cq")));
                }
                cursor.close();

                //load worked ITU zones
                querySQL = "SELECT DISTINCT il.itu   FROM   ituList il\n" +
                        "inner join  QSLTable q\n" +
                        "on  il.grid =UPPER(SUBSTR(q.gridsquare,1,4))";
                cursor = db.rawQuery(querySQL, null);
                while (cursor.moveToNext()) {
                    GeneralVariables.addItuZone(cursor.getInt(cursor.getColumnIndex("itu")));
                }
                cursor.close();

                Log.d(TAG, "run: zone import done");
            }
        });

    }


    /**
     * Check whether the worked callsign exists; if so, return TRUE and update isLotW_QSL,
     *
     * @param record record
     * @return whether it exists
     */
    @SuppressLint("Range")
    public boolean checkQSLCallsign(QSLRecord record) {
        QSLRecord newRecord = record;
        newRecord.id = -1;
        //check whether the callsign already exists
        String querySQL = "select * from QslCallsigns WHERE (callsign=?)" +
                "and (startTime=?) and(finishTime=?)" +
                "and(mode=?)";

        Cursor cursor = db.rawQuery(querySQL, new String[]{
                record.getToCallsign()
                , record.getStartTime()
                , record.getEndTime()
                , record.getMode()});
        if (cursor.getCount() > 0) {
            cursor.moveToFirst();
            newRecord.isLotW_QSL = cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1
                    || record.isLotW_QSL;
            newRecord.id = cursor.getLong(cursor.getColumnIndex("ID"));
        }
        cursor.close();
//        if (newRecord.id != -1) {//record already exists
//            querySQL = "UPDATE   QslCallsigns set isLotW_QSL=? WHERE ID=?";
//            db.execSQL(querySQL, new Object[]{newRecord.isLotW_QSL ? "1" : "0", newRecord.id});
//        }
        return newRecord.id != -1;//
    }

    @SuppressLint("Range")
    public boolean checkIsQSL(QSLRecord record) {
        QSLRecord newRecord = record;
        newRecord.id = -1;
        //check whether the log record already exists
        String querySQL = "select * from QSLTable WHERE (call=?)" +
                "and (qso_date=?) and(time_on=?)" +
                "and(mode=?)";

        Cursor cursor = db.rawQuery(querySQL, new String[]{
                record.getToCallsign()
                , record.getQso_date()
                , record.getTime_on()
                , record.getMode()});
        if (cursor.getCount() > 0) {
            cursor.moveToFirst();
            newRecord.isLotW_QSL = cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1
                    || record.isLotW_QSL;
            newRecord.id = cursor.getLong(cursor.getColumnIndex("id"));
        }
        cursor.close();

//        if (newRecord.id != -1) {//record already exists
//            querySQL = "UPDATE   QSLTable set isLotW_QSL=? WHERE ID=?";
//            db.execSQL(querySQL, new Object[]{newRecord.isLotW_QSL ? "1" : "0", newRecord.id});
//        }
        return newRecord.id != -1;//
    }

    /** Importers run this synchronously on their own workers. Report success only after commit. */
    public boolean doInsertQSLData(QSLRecord record, AfterInsertQSLData callback) {
        if (record.getToCallsign() == null) {
            if (callback != null) callback.doAfterInsert(true, true);
            return false;
        }
        // Serialize both duplicate checks and both table updates against live QSOs.
        boolean inserted;
        db.beginTransaction();
        try {
            inserted = insertQsl(record);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        if (callback != null) callback.doAfterInsert(false, inserted);
        return true;
    }

    private boolean insertQsl(QSLRecord record) {
        String querySQL;
        if (!checkQSLCallsign(record)) {//add if no record exists
            querySQL = "INSERT INTO  QslCallsigns (callsign" +
                    ",isQSL,isLotW_import,isLotW_QSL" +
                    ",startTime,finishTime,mode,grid,band,band_i)" +
                    "values(?,?,?,?,?,?,?,?,?,?)";
            db.execSQL(querySQL, new Object[]{record.getToCallsign()
                    , record.isQSL ? 1 : 0//manually confirmed
                    , record.isLotW_import ? 1 : 0//imported from LoTW
                    , record.isLotW_QSL ? 1 : 0//confirmed via LoTW
                    , record.getStartTime()
                    , record.getEndTime()
                    , record.getMode()
                    , record.getToMaidenGrid()
                    , BaseRigOperation.getFrequencyAllInfo(record.getBandFreq())
                    , record.getBandFreq()});
        } else {
            if (record.isQSL) {
                db.execSQL("UPDATE  QslCallsigns  SET isQSL=? " +
                                "WHERE  (callsign=?)AND(startTime=?)AND(finishTime=?)AND(mode=?)"
                        , new Object[]{1, record.getToCallsign(), record.getStartTime()
                                , record.getEndTime(), record.getMode()});
            }
            if (record.isLotW_import) {
                db.execSQL("UPDATE  QslCallsigns  SET isLotW_import=? " +
                                "WHERE  (callsign=?)AND(startTime=?)AND(finishTime=?)AND(mode=?)"
                        , new Object[]{1, record.getToCallsign(), record.getStartTime()
                                , record.getEndTime(), record.getMode()});
            }

            if (record.isLotW_QSL) {
                db.execSQL("UPDATE  QslCallsigns  SET isLotW_QSL=? " +
                                "WHERE  (callsign=?)AND(startTime=?)AND(finishTime=?)AND(mode=?)"
                        , new Object[]{1, record.getToCallsign(), record.getStartTime()
                                , record.getEndTime(), record.getMode()});
            }
            if (record.getToMaidenGrid().length() >= 4) {
                db.execSQL("UPDATE  QslCallsigns  SET grid=? " +
                                "WHERE  (callsign=?)AND(startTime=?)AND(finishTime=?)AND(mode=?)"
                        , new Object[]{record.getToMaidenGrid(), record.getToCallsign(), record.getStartTime()
                                , record.getEndTime(), record.getMode()});
            }

        }


        if (!checkIsQSL(record)) {//add if no log record exists
            querySQL = "INSERT INTO QSLTable(call, isQSL,isLotW_import,isLotW_QSL,gridsquare, mode, rst_sent, rst_rcvd, qso_date, " +
                    "time_on, qso_date_off, time_off, band, freq, station_callsign, my_gridsquare," +
                    "comment, tx_rf_hz)VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

            db.execSQL(querySQL, new Object[]{record.getToCallsign()
                    , String.valueOf(record.isQSL ? 1 : 0)
                    , String.valueOf(record.isLotW_import ? 1 : 0)
                    , String.valueOf(record.isLotW_QSL ? 1 : 0)
                    , record.getToMaidenGrid()
                    , record.getMode()
                    , String.valueOf(record.getSendReport())
                    , String.valueOf(record.getReceivedReport())
                    , record.getQso_date()
                    , record.getTime_on()

                    , record.getQso_date_off()
                    , record.getTime_off()
                    , record.getBandLength()//band (wavelength)//RigOperationConstant.getMeterFromFreq(qslRecord.getBandFreq())
                    , BaseRigOperation.getFrequencyFloat(record.getBandFreq())
                    , record.getMyCallsign()
                    , record.getMyMaidenGrid()
                    , record.getComment(), record.getTransmitRfHz()});
            return true;
        } else {
            if (record.isQSL) {
                db.execSQL("UPDATE  QSLTable  SET isQSL=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{1, record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }
            if (record.isLotW_import) {
                db.execSQL("UPDATE  QSLTable  SET isLotW_import=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{1, record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }
            if (record.isLotW_QSL) {
                db.execSQL("UPDATE  QSLTable  SET isLotW_QSL=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{1, record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }
            if (record.getToMaidenGrid().length() >= 4) {
                db.execSQL("UPDATE  QSLTable  SET gridsquare=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{record.getToMaidenGrid(), record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }
            if (record.getMyMaidenGrid().length() >= 4) {
                db.execSQL("UPDATE  QSLTable  SET my_gridsquare=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{record.getMyMaidenGrid(), record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }
            if (record.getSendReport() > -100) {
                db.execSQL("UPDATE  QSLTable  SET rst_sent=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{record.getSendReport(), record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }
            if (record.getReceivedReport() > -100) {
                db.execSQL("UPDATE  QSLTable  SET rst_rcvd=? " +
                                " WHERE (call=?) and (qso_date=?) and(time_on=?) and(mode=?)"
                        , new Object[]{record.getReceivedReport(), record.getToCallsign()
                                , record.getQso_date()
                                , record.getTime_on()
                                , record.getMode()});
            }

        }
        return false;
    }

    /**
     * Get the worked callsigns
     */
    @SuppressLint("DefaultLocale")
    static class GetAllQSLCallsign {
        public static void get(SQLiteDatabase db) {
            RadioState radio = RadioState.current();

            //String querySQL = "select distinct [call] from QSLTable where freq=?";
            //get worked callsigns by band (wavelength) instead
			
			String querySQL;
			int qsoFilterMode=0;
			int qsoFilterValue=0;
			
			switch (preferences().qsoFilterOpt) {
				case 0:
					qsoFilterMode=0;
					qsoFilterValue=0;
					break;
				case 1:
					qsoFilterMode=2;
					qsoFilterValue=1;
					break;
				case 2:
					qsoFilterMode=2;
					qsoFilterValue=4;
					break;
				case 3:
					qsoFilterMode=2;
					qsoFilterValue=8;
					break;	
				case 4:
					qsoFilterMode=1;
					qsoFilterValue=0;
					break;		
				case 5:
					qsoFilterMode=1;
					qsoFilterValue=30;
					break;		
				case 6: // 7 days (was 365)
					qsoFilterMode=1;
					qsoFilterValue=7;
					break;			
			}	
			
			
			switch (qsoFilterMode) {
				case 0: // forever (ever worked)
					querySQL = "select distinct [call] from QSLTable where band=? and mode=? and station_callsign=?";
					break;
				case 1: // Mode=1 N days
					querySQL = 	"select distinct [call] from QSLTable where band=? and mode=? and station_callsign=?" +
								"and qso_date >= strftime('%Y%m%d', 'now', 'utc', '-" + qsoFilterValue + " day') " +
								"and qso_date_off >= strftime('%Y%m%d', 'now', 'utc', '-" + qsoFilterValue + " day') ";
					break;
				case 2: //HOUR=within N hours
					querySQL = 	"select distinct [call] from QSLTable where band=? and mode=? and station_callsign=?" +
								"and ( "+
								"datetime(substr(qso_date, 1, 4) || '-' || substr(qso_date, 5, 2) || '-' || substr(qso_date, 7, 2) || ' ' || substr(time_on, 1, 2) || ':' || substr(time_on, 3, 2) || ':' || substr(time_on, 5, 2)) >= datetime('now', 'utc' , '-" + qsoFilterValue + " hour') "+
								"OR "+
								"datetime(substr(qso_date_off, 1, 4) || '-' || substr(qso_date_off, 5, 2) || '-' || substr(qso_date_off, 7, 2) || ' ' ||  substr(time_off, 1, 2) || ':' || substr(time_off, 3, 2) || ':' || substr(time_off, 5, 2)) >= datetime('now', 'utc', '-" + qsoFilterValue + " hour')"+
								")";
					break;
				default:
					throw new IllegalArgumentException("Unknown mode: " + qsoFilterMode);
			}
			//querySQL = 	"select * from qsltable where band=?";			
			Log.d(TAG,"------"+querySQL+"-----");
			
			
            Cursor cursor = db.rawQuery(querySQL, new String[]{
                    BaseRigOperation.getMeterFromFreq(	radio.band),
														radio.isFT4 ? "FT4" : "FT8",
														preferences().myCallsign
					});
			
			
            ArrayList<String> callsigns = new ArrayList<>();
            while (cursor.moveToNext()) {
                @SuppressLint("Range")
                String s = cursor.getString(cursor.getColumnIndex("call"));
                if (s != null) {
					Log.d(TAG,"Filtered callsign: "+s);
                    callsigns.add(s);
                }
            }
            cursor.close();

            querySQL = "select distinct [call] from QSLTable where band<>?";
            cursor = db.rawQuery(querySQL, new String[]{
                    BaseRigOperation.getMeterFromFreq(radio.band)});

            ArrayList<String> other_callsigns = new ArrayList<>();
            while (cursor.moveToNext()) {
                @SuppressLint("Range")
                String s = cursor.getString(cursor.getColumnIndex("call"));
                if (s != null) {
                    other_callsigns.add(s);
                }
            }
            cursor.close();
            if (!radio.isCurrent()) {
                // A route change can invalidate this read even when the dial returns to the same band.
                if (radio.sameSession(RadioState.current())) ORDERED.execute(() -> get(db));
                return;
            }
            GeneralVariables.QSL_Callsign_list = callsigns;
            GeneralVariables.QSL_Callsign_list_other_band = other_callsigns;
        }

    }
}
