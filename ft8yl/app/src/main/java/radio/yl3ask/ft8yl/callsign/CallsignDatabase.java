package radio.yl3ask.ft8yl.callsign;
/**
 * Database for callsign location lookup, kept in memory. Source: CTY.DAT
 * @author BG7YOZ
 * 2023-03-20
 * 2025/7/2 BV6LC fix memory leak of this.context
 * this.mContext = appCtx;
 */

import radio.yl3ask.ft8yl.database.DatabaseWork;

import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.CancellationSignal;
import android.util.Log;

import androidx.annotation.Nullable;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.maidenhead.LatLng;

import java.util.ArrayList;

import radio.yl3ask.ft8yl.LogExt;

public class CallsignDatabase extends SQLiteOpenHelper {
    private static final String TAG = "CallsignDatabase";
    @SuppressLint("StaticFieldLeak")
    private static CallsignDatabase instance;
    private final Context context;
    private SQLiteDatabase db;

    public static synchronized CallsignDatabase getInstance(@Nullable Context context, @Nullable String databaseName, int version) {
        if (instance == null) {
			Context appCtx = context.getApplicationContext();
			instance = new CallsignDatabase(appCtx, databaseName, null, version);
            //instance = new CallsignDatabase(context, databaseName, null, version);
        }
        return instance;
    }


    public CallsignDatabase(@Nullable Context context, @Nullable String name
            , @Nullable SQLiteDatabase.CursorFactory factory, int version) {
        //super(context, name, factory, version);
        //this.context = context.getApplicationContext();
		//Context appCtx = context.getApplicationContext();
		super(context, name, factory, version);
		this.context = context;
		//this.mContext = appCtx;

        //Open the database; if the database does not exist, onCreate is called to initialize it
        db = this.getWritableDatabase();
    }

    public SQLiteDatabase getDb() {
        return db;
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
        createTables();//create tables
        DatabaseWork.LOOKUPS.execute(() -> importCountries(context, sqLiteDatabase));
    }

    @Override
    public void onUpgrade(SQLiteDatabase sqLiteDatabase, int i, int i1) {

    }


    private void createTables() {
        try {
            db.execSQL("CREATE TABLE countries (\n" +
                    "id INTEGER NOT NULL PRIMARY KEY,\n" +
                    "CountryNameEn TEXT,\n" +
                    "CountryNameCN TEXT,\n" +
                    "CQZone INTEGER,\n" +
                    "ITUZone INTEGER,\n" +
                    "Continent TEXT,\n" +
                    "Latitude REAL,\n" +
                    "Longitude REAL,\n" +
                    "GMT_offset REAL,\n" +
                    "DXCC TEXT)");
            db.execSQL("CREATE INDEX countries_id_IDX ON countries (id)");

            db.execSQL("CREATE TABLE callsigns (countryId INTEGER NOT NULL,callsign TEXT)");
            db.execSQL("CREATE INDEX callsigns_callsign_IDX ON callsigns (callsign)");

            db.execSQL("CREATE INDEX countries_id_IDX_MORE ON countries (id,CountryNameEn,CountryNameCN,CQZone,ITUZone,DXCC)");
            db.execSQL("CREATE INDEX callsigns_countryId_IDX ON callsigns (countryId)");
        } catch (Exception e) {
            Log.e(TAG, e.getMessage());

        }
    }

    /** Queued behind the initial import. A match is delivered on main. */
    public DatabaseWork.Request getCallsignInformation(String callsign, OnAfterQueryCallsignLocation callback) {
        return DatabaseWork.LOOKUPS.query(signal -> getCallsignInfo(db, callsign, signal), info -> {
            if (info != null) callback.doOnAfterQueryCallsignLocation(info);
        }, error -> Log.w(TAG, "Country lookup unavailable", error));
    }

    public CallsignInfo getCallInfo(String callsign) {
        return getCallsignInfo(db, callsign);
    }

    /**
     * Update location and lat/lon info in the messages
     *
     * @param messages worker-owned batch of history rows
     */
    public static synchronized void getMessagesLocation(SQLiteDatabase db, ArrayList<Ft8Message> messages) {
        for (Ft8Message msg : messages) {
			LogExt.d(TAG, "====Country 2====From " + msg.callsignFrom+ " "+msg.i3 +" "+ msg.n3);
			
            if (msg.i3==0 && msg.n3==0) {
				LogExt.d(TAG, "Free text, skipping lookup: " + msg.callsignFrom+ " "+msg.i3 +" "+ msg.n3);
				continue;//skip free text
			}
			
            CallsignInfo fromCallsignInfo = getCallsignInfo(db,
                    msg.callsignFrom.replace("<","").replace(">",""));
            if (fromCallsignInfo != null) {
                    msg.fromDxcc = !GeneralVariables.getDxccByPrefix(fromCallsignInfo.DXCC);
                    msg.fromItu = !GeneralVariables.getItuZoneById(fromCallsignInfo.ITUZone);
                    msg.fromCq = !GeneralVariables.getCqZoneById(fromCallsignInfo.CQZone);
					LogExt.d(TAG, "====Country 2====From " + msg.callsignFrom+ " Dx:"+msg.fromDxcc+ " ITU:"+msg.fromItu + " fromCq:"+ msg.fromCq + " CQZone:"+fromCallsignInfo.CQZone +" "+GeneralVariables.getCqZoneById(fromCallsignInfo.CQZone));
                    msg.fromWhere = fromCallsignInfo.CountryNameEn;

                    msg.fromLatLng = new LatLng(fromCallsignInfo.Latitude, fromCallsignInfo.Longitude * -1);
            }

            if (msg.checkIsCQ() || msg.getCallsignTo().contains("...")) {//skip CQ
                continue;
            }

            CallsignInfo toCallsignInfo = getCallsignInfo(db,
                    msg.callsignTo.replace("<","").replace(">",""));
					
            if (toCallsignInfo != null) {
                msg.toDxcc = !GeneralVariables.getDxccByPrefix(toCallsignInfo.DXCC);
                msg.toItu = !GeneralVariables.getItuZoneById(toCallsignInfo.ITUZone);
                msg.toCq = !GeneralVariables.getCqZoneById(toCallsignInfo.CQZone); // whether the CQZone exists

                msg.toWhere = toCallsignInfo.CountryNameEn;

                msg.toLatLng = new LatLng(toCallsignInfo.Latitude, toCallsignInfo.Longitude*-1);
            }
        }
    }
	// Get callsign country BV6LC
    private static CallsignInfo getCallsignInfo(SQLiteDatabase db, String callsign) {
        return getCallsignInfo(db, callsign, null);
    }

    @SuppressLint("Range")
    private static CallsignInfo getCallsignInfo(SQLiteDatabase db, String callsign, CancellationSignal signal) {
        CallsignInfo callsignInfo = null;

        String querySQL = "select a.*,b.* from callsigns as a left join countries as b on a.countryId =b.id \n" +
                "WHERE (SUBSTR(?,1,LENGTH(callsign))=callsign) OR (callsign=\"=\"||?)\n" +
                "order by LENGTH(callsign) desc\n" +
                "LIMIT 1";

        try (Cursor cursor = db.rawQuery(querySQL,
                new String[]{callsign.toUpperCase(), callsign.toUpperCase()}, signal)) {
            if (cursor.moveToFirst()) {
                callsignInfo = new CallsignInfo(callsign.toUpperCase()
                        , cursor.getString(cursor.getColumnIndex("CountryNameEn"))
                        , cursor.getString(cursor.getColumnIndex("CountryNameCN"))
                        , cursor.getInt(cursor.getColumnIndex("CQZone"))
                        , cursor.getInt(cursor.getColumnIndex("ITUZone"))
                        , cursor.getString(cursor.getColumnIndex("Continent"))
                        , cursor.getFloat(cursor.getColumnIndex("Latitude"))
                        , cursor.getFloat(cursor.getColumnIndex("Longitude"))
                        , cursor.getFloat(cursor.getColumnIndex("GMT_offset"))
                        , cursor.getString(cursor.getColumnIndex("DXCC")));
            }
        }
        return callsignInfo;
    }


    private static void importCountries(Context context, SQLiteDatabase db) {
        db.beginTransaction();
        try {
            Log.d(TAG, "Importing callsign location data...");
            String insertCountriesSQL = "INSERT INTO countries (id,CountryNameEn,CountryNameCN,CQZone" +
                    ",ITUZone,Continent,Latitude,Longitude,GMT_offset,DXCC)\n" +
                    "VALUES(?,?,?,?,?,?,?,?,?,?)";

            ArrayList<CallsignInfo> callsignInfos =
                    CallsignFileOperation.getCallSingInfoFromFile(context);
            ContentValues values = new ContentValues();
            for (int i = 0; i < callsignInfos.size(); i++) {
                CallsignInfo info = callsignInfos.get(i);
                db.execSQL(insertCountriesSQL, new Object[]{i, info.CountryNameEn, info.CountryNameCN,
                        info.CQZone, info.ITUZone, info.Continent, info.Latitude, info.Longitude,
                        info.GMT_offset, info.DXCC});
                values.put("countryId", i);
                for (String call : CallsignFileOperation.getCallsigns(info.CallSign)) {
                    values.put("callsign", call);
                    db.insertOrThrow("callsigns", null, values);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
