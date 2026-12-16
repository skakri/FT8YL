package radio.yl3ask.ft8yl.count;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * Database queries for QSO log statistics.
 * Note: location stats are grid-based. Callsign-prefix stats would be more accurate but too slow for interactive use.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.database.DatabaseWork;

import android.annotation.SuppressLint;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.CancellationSignal;
import java.util.function.Consumer;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.callsign.CallsignInfo;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;

import java.util.ArrayList;

public class CountDbOpr {

    public enum ChartType {Bar, Pie, Line, None}
    public static final int ChartBar=0;
    public static final int ChartPie=1;
    public static final int ChartLine=2;
    public static final int ChartNone=3;

    private final SQLiteDatabase db;
    private final CancellationSignal signal;
    private final ArrayList<CountInfo> charts = new ArrayList<>();

    private CountDbOpr(SQLiteDatabase db, CancellationSignal signal) {
        this.db = db;
        this.signal = signal;
    }

    /** One request per screen. Deliver the complete chart list on main in display order. */
    public static DatabaseWork.Request load(SQLiteDatabase db, Consumer<ArrayList<CountInfo>> ready,
                                            Consumer<RuntimeException> failed) {
        return DatabaseWork.ORDERED.query(signal -> {
            CountDbOpr counts = new CountDbOpr(db, signal);
            counts.total();
            counts.completion("SELECT count(*) FROM dxccList",
                    "SELECT dl.aname, count(*) FROM dxcc_grid dg JOIN QSLTable q " +
                    "ON dg.grid=upper(substr(q.gridsquare,1,4)) LEFT JOIN dxccList dl ON dg.dxcc=dl.dxcc " +
                    "GROUP BY dg.dxcc, dl.aname ORDER BY count(*) DESC",
                    false, R.string.dxcc_completion_statistics, R.string.count_total_dxcc,
                    R.string.count_dxcc_proportion);
            counts.completion("SELECT count(DISTINCT cqzone) FROM cqzoneList",
                    "SELECT cqzone, count(*) FROM cqzoneList z JOIN QSLTable q " +
                    "ON z.grid=upper(substr(q.gridsquare,1,4)) GROUP BY cqzone ORDER BY count(*) DESC",
                    true, R.string.count_cqzone_completed, R.string.count_total_cqzone,
                    R.string.count_cqzone_proportion);
            counts.completion("SELECT count(DISTINCT itu) FROM ituList",
                    "SELECT itu, count(*) FROM ituList z JOIN QSLTable q " +
                    "ON z.grid=upper(substr(q.gridsquare,1,4)) GROUP BY itu ORDER BY count(*) DESC",
                    true, R.string.itu_completion_statistics, R.string.count_total_itu,
                    R.string.count_itu_completed_scale);
            counts.bands();
            counts.distance();
            return counts.charts;
        }, ready, failed);
    }

    private void completion(String totalSql, String workedSql, boolean zone,
                            int title, int summary, int proportion) {
        int total;
        try (Cursor cursor = db.rawQuery(totalSql, null, signal)) {
            cursor.moveToFirst();
            total = cursor.getInt(0);
        }
        ArrayList<CountValue> worked = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(workedSql, null, signal)) {
            while (cursor.moveToNext()) {
                String name = cursor.getString(0);
                if (zone) name = String.format(GeneralVariables.getStringFromResource(R.string.count_zone), name);
                worked.add(new CountValue(cursor.getInt(1), name));
            }
        }
        charts.add(new CountInfo("", ChartType.Bar, GeneralVariables.getStringFromResource(title), worked));
        if (total == 0) return;
        int done = worked.size();
        ArrayList<CountValue> values = new ArrayList<>();
        values.add(new CountValue(done, GeneralVariables.getStringFromResource(R.string.count_completed)));
        values.add(new CountValue(total - done, GeneralVariables.getStringFromResource(R.string.count_incomplete)));
        charts.add(new CountInfo(String.format(GeneralVariables.getStringFromResource(summary),
                total, done, 100f * done / total), ChartType.Pie,
                GeneralVariables.getStringFromResource(proportion), values));
    }

    private void bands() {
        int total = 0;
        ArrayList<CountValue> values = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT upper(band), count(*) FROM QSLTable " +
                "GROUP BY upper(band) ORDER BY count(*) DESC", null, signal)) {
            while (cursor.moveToNext()) {
                int count = cursor.getInt(1);
                total += count;
                values.add(new CountValue(count, cursor.getString(0)));
            }
        }
        StringBuilder info = new StringBuilder(String.format(
                GeneralVariables.getStringFromResource(R.string.count_total), total));
        for (CountValue value : values) info.append(String.format("\n%s:\t%d", value.name, value.value));
        charts.add(new CountInfo(info.toString(), ChartType.Pie,
                GeneralVariables.getStringFromResource(R.string.band_statistics), values));
    }

    private void total() {
        try (Cursor cursor = db.rawQuery("SELECT count(*), count(DISTINCT [call]), " +
                "sum(isQSL=1 OR isLotW_QSL=1), sum(isLotW_QSL=1) FROM QSLTable", null, signal)) {
            cursor.moveToFirst();
            int logCount = cursor.getInt(0);
            int callsignCount = cursor.getInt(1);
            int isQslCount = cursor.getInt(2);
            int isLotwQslCount = cursor.getInt(3);
            float qslPercent = logCount == 0 ? 0 : 100f * isQslCount / logCount;
            ArrayList<CountValue> values=new ArrayList<>();
            values.add(new CountValue(isQslCount,GeneralVariables.getStringFromResource(R.string.count_confirmed)));
            values.add(new CountValue(logCount-isQslCount,GeneralVariables.getStringFromResource(R.string.count_unconfirmed)));
            StringBuilder stringBuilder=new StringBuilder();
            stringBuilder.append(GeneralVariables.getStringFromResource(R.string.count_total_logs));
            stringBuilder.append("\n"+GeneralVariables.getStringFromResource(R.string.count_confirmed_log));
            stringBuilder.append("\n"+GeneralVariables.getStringFromResource(R.string.count_lotw_confirmed));
            stringBuilder.append("\n"+GeneralVariables.getStringFromResource(R.string.count_manually_confirmed));
            stringBuilder.append("\n"+GeneralVariables.getStringFromResource(R.string.count_confirmed_proportion));
            stringBuilder.append("\n"+GeneralVariables.getStringFromResource(R.string.count_tota_callsigns));
            charts.add(new CountInfo(

                    String.format(stringBuilder.toString()
                    ,logCount,isQslCount,isLotwQslCount,isQslCount-isLotwQslCount,qslPercent,callsignCount)
                    ,ChartType.Pie,GeneralVariables.getStringFromResource(R.string.confirmation_statistics)
                    ,values));
        }
    }

    @SuppressLint("Range")
    private void distance() {
        double maxDistance=-1;
        String maxDistanceGrid="";
        double minDistance=6553500f;
        String minDistanceGrid="";

        ArrayList<CountValue> values=new ArrayList<>();

        ArrayList<String> bands=new ArrayList<>();
        String querySQL="select DISTINCT band from QSLTable q WHERE gridsquare<>\"\"";
        try (Cursor c = db.rawQuery(querySQL, null, signal)) {
            while (c.moveToNext()) {
                bands.add(c.getString(c.getColumnIndex("band")));
            }
        }

        for (String band : bands) {
            signal.throwIfCanceled();

            querySQL = "SELECT DISTINCT SUBSTR(gridsquare,1,4) as g FROM QSLTable q where (gridsquare <>\"\")and(band=?)";
            double max=-1;
            String maxGrid="";
            double min=6553500f;
            String minGrid="";

            try (Cursor cursor = db.rawQuery(querySQL, new String[]{band}, signal)) {
                while (cursor.moveToNext()) {
                    signal.throwIfCanceled();
                    String grid = cursor.getString(cursor.getColumnIndex("g"));
                    double distance = MaidenheadGrid.getDist(grid, preferences().myMaidenheadGrid);
                    if (distance > maxDistance) {
                        maxDistance = distance;
                        maxDistanceGrid = grid;
                    }
                    if (distance < minDistance) {
                        minDistance = distance;
                        minDistanceGrid = grid;
                    }

                    if (distance > max) {
                        max = distance;
                        maxGrid = grid;
                    }
                    if (distance < min) {
                        min = distance;
                        minGrid = grid;
                    }

                }
            }

            if ((max>-1)&&(min<6553500f)){
                values.add(new CountValue((int) Math.round(max),String.format(
                        GeneralVariables.getStringFromResource(R.string.maximum_distance)
                        ,getQSLInfo(maxGrid))));
                values.add(new CountValue((int) Math.round(min),String.format(
                        GeneralVariables.getStringFromResource(R.string.minimum_distance)
                        ,getQSLInfo(minGrid))));
            }
        }

       String info=String.format(GeneralVariables.getStringFromResource(R.string.count_distance_info)
               ,maxDistance,maxDistanceGrid,minDistance,minDistanceGrid);

        if ((maxDistance>0)&&(minDistance<6553500f)){
            charts.add(new CountInfo(info
                    ,ChartType.None
                    ,GeneralVariables.getStringFromResource(R.string.distance_statistics)
                    ,values));
        }
    }

    @SuppressLint("Range")
    private String getQSLInfo(String grid){
        String querySQL="SELECT call,band,freq,qso_date,time_on,gridsquare  FROM QSLTable q " +
                "where SUBSTR(gridsquare,1,4) =? LIMIT 1";
        StringBuilder result=new StringBuilder();
        int breakLine=0;
        try (Cursor cursor = db.rawQuery(querySQL, new String[]{grid}, signal)) {
            while (cursor.moveToNext()) {
                String call = cursor.getString(cursor.getColumnIndex("call"));
                String band = cursor.getString(cursor.getColumnIndex("band"));
                String freq = cursor.getString(cursor.getColumnIndex("freq"));
                String gridsquare = cursor.getString(cursor.getColumnIndex("gridsquare"));

                // Look up the callsign's location
                CallsignInfo callsignInfo = GeneralVariables.callsignDatabase.getCallInfo(call);
                String callInfoStr = (callsignInfo != null && callsignInfo.toString() != null)
                        ? callsignInfo.toString() : "ERR"; //BV6LC

                if (breakLine > 0) result.append("\n");
                result.append(String.format("%s %s(%s) %s\n %s", call, freq, band
                        , gridsquare, callInfoStr));
                breakLine++;
            }
        }
        return  result.toString();
    }

    static public class CountInfo{
        public String title;
        public String info;
        public ArrayList<CountValue> values=null;
        public ChartType chartType;

        public CountInfo(String info,ChartType chartType,String title
                , ArrayList<CountValue> values) {
            this.info = info;
            this.values = values;
            this.title=title;
            this.chartType=chartType;
        }
    }

    static public class CountValue{
        public int value;
        public String name;

        public CountValue(int value, String name) {
            this.value = value;
            this.name = name;
        }
    }

}
