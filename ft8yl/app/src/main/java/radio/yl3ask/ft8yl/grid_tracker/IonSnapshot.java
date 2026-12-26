package radio.yl3ask.ft8yl.grid_tracker;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import radio.yl3ask.ft8yl.propagation.SporadicE;

/** A global Propotrack snapshot. Each product can be absent or expire independently. */
final class IonSnapshot {
    static final long MINUTE = 60_000L, SLOT = 10 * MINUTE;
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    static final IonSnapshot EMPTY = new IonSnapshot(new JSONObject(), 0, 0);

    final long time, fluxTime, f2Time;
    final double flux;
    final float[] fo, coverage;
    final double[][] regions;
    final SporadicE es;

    static IonSnapshot parse(String json, long now) {
        try {
            JSONObject data = new JSONObject(json);
            long time = data.optLong("time", 0);
            if (time <= 0 || time % SLOT != 0 || time > now || now - time > 72 * 60 * MINUTE) return EMPTY;
            return new IonSnapshot(data, time, now);
        } catch (org.json.JSONException invalid) {
            return EMPTY;
        }
    }

    private IonSnapshot(JSONObject data, long time, long now) {
        this.time = time;
        long latest = 0;
        double value = Double.NaN;
        JSONArray history = data.optJSONArray("flux");
        if (history != null) {
            for (int i = 0; i < history.length(); i++) {
                JSONArray pair = history.optJSONArray(i);
                if (pair == null) continue;
                long seconds = pair.optLong(0, 0);
                double sfi = pair.optDouble(1);
                // The collector runs after the slot boundary. KC2G can be a few seconds newer.
                if (seconds > latest && seconds <= now / 1000 && seconds < (time + SLOT) / 1000 && sfi >= 40 && sfi <= 400) {
                    latest = seconds;
                    value = sfi;
                }
            }
        }
        fluxTime = latest * 1000;
        flux = value;

        JSONObject f2 = data.optJSONObject("f2");
        long valid = f2 == null ? 0 : f2.optLong("time", 0);
        float[] frequencies = null, weights = null;
        if (valid > 0 && valid <= time && time - valid <= 360 * MINUTE) {
            frequencies = grid(f2.optJSONArray("fo"), 9000, 100);
            weights = grid(f2.optJSONArray("cover"), 20, 20);
        }
        fo = frequencies;
        coverage = weights;
        f2Time = fo != null && coverage != null ? valid : 0;
        regions = rows(data.optJSONArray("regions"), false);
        double[][] cells = rows(data.optJSONArray("cells"), true);
        es = cells == null ? null : new SporadicE(cells);
    }

    private static float[] grid(JSONArray values, int max, int scale) {
        if (values == null || values.length() != 37 * 72) return null;
        float[] grid = new float[values.length()];
        for (int i = 0; i < grid.length; i++) {
            double value = values.optDouble(i);
            if (!(value >= 0 && value <= max)) return null;
            grid[i] = (float) (value / scale);
        }
        return grid;
    }

    private static double[][] rows(JSONArray list, boolean es) {
        if (list == null || list.length() > 512) return null;
        double[][] rows = new double[list.length()][];
        for (int i = 0; i < rows.length; i++) {
            JSONObject row = list.optJSONObject(i);
            if (row == null) return null;
            double lat = row.optDouble("lat"), lon = row.optDouble("lon");
            double f = row.optDouble(es ? "muf" : "fo");
            if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && f > 0 && f <= (es ? 162 : 25))) return null;
            double m = es || !row.has("m") ? 0 : row.optDouble("m");
            if (!(m == 0 || m >= 1.5 && m <= 4.5)) return null;
            rows[i] = new double[]{lat, lon, f, m};
        }
        return rows;
    }

    boolean hasFlux(long now) { return fluxTime > 0 && fluxTime <= now && time <= now && now - fluxTime <= 72 * 60 * MINUTE; }
    // Ionosphere.corrected fades corrections with age. After a day about 2% is left.
    boolean fresh(long now) { return time > 0 && time <= now && now - time <= 24 * 60 * MINUTE; }
    boolean hasF2(long now) { return fresh(now) && f2Time > 0; }
    boolean hasRegions(long now) { return fresh(now) && regions != null && regions.length > 0; }
    boolean hasEs(long now) { return es != null && time <= now && now - time < 20 * MINUTE; }
    boolean usable(long now) {
        return hasFlux(now) || hasF2(now) || hasRegions(now) || hasEs(now);
    }

    static String utc(long stamp) { return UTC.format(Instant.ofEpochMilli(stamp)); }

    String sources(long now, boolean monthly) {
        String source = monthly ? "NOAA monthly" : "assumed";
        if (hasFlux(now)) source = "KC2G " + age(fluxTime, now);
        if (hasF2(now)) source += ", GloTEC " + age(f2Time, now);
        if (hasRegions(now)) source += ", GIRO " + age(time, now);
        return source;
    }

    private static String age(long stamp, long now) {
        long hours = (now - stamp) / (60 * MINUTE);
        return hours >= 12 ? hours + "h ago" : utc(stamp) + " UTC";
    }
}
