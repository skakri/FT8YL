package radio.yl3ask.ft8yl.propagation;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NOAA SWPC D-Region Absorption Prediction (drap_global_frequencies.txt): the highest frequency
 * with 1 dB of absorption from solar X-ray flares and energetic protons, on a latitude/longitude
 * grid. Quiet-day daytime absorption is not in it; PathMuf estimates that separately.
 */
public final class Drap {
    private final double[] lats; // north to south
    private final double[] lons; // west to east
    private final double[][] mhz;
    public final String validAt;
    /** What the absorption comes from, or that its X-ray data is late. Null on a quiet day. */
    public final String cause;

    private Drap(double[] lats, double[] lons, double[][] mhz, String validAt, String cause) {
        this.lats = lats;
        this.lons = lons;
        this.mhz = mhz;
        this.validAt = validAt;
        this.cause = cause;
    }

    /** Reject missing, stale or future timestamps and incomplete grids. */
    public static Drap current(String text, long now) {
        if (text == null) return null;
        try {
            Drap table = parse(text);
            if (table == null || table.lats.length != 90 || table.lons.length != 90) return null;
            for (int i = 0; i < 90; i++) {
                if (table.lats[i] != 89 - 2 * i || table.lons[i] != -178 + 4 * i) return null;
                for (double value : table.mhz[i]) if (!Double.isFinite(value) || value < 0) return null;
            }
            DateTimeFormatter format = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm 'UTC'", java.util.Locale.US)
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT);
            long age = now - LocalDateTime.parse(table.validAt, format).toInstant(ZoneOffset.UTC).toEpochMilli();
            return age >= 0 && age < 3600_000L ? table : null;
        } catch (DateTimeException | NumberFormatException badData) {
            return null;
        }
    }

    /** Null if the text is not a D-RAP table. */
    public static Drap parse(String text) {
        double[] lons = null;
        String validAt = "";
        List<Double> lats = new ArrayList<>();
        List<double[]> rows = new ArrayList<>();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (t.startsWith("#")) {
                int at = t.indexOf("Valid At :");
                if (at >= 0) validAt = t.substring(at + "Valid At :".length()).trim();
                continue;
            }
            int bar = t.indexOf('|');
            if (bar < 0) {
                if (lons == null && t.matches("[-0-9.\\s]+")) lons = numbers(t);
                continue;
            }
            try {
                lats.add(Double.parseDouble(t.substring(0, bar).trim()));
                rows.add(numbers(t.substring(bar + 1)));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (lons == null || rows.isEmpty()) return null;
        for (double[] row : rows) if (row.length != lons.length) return null;
        double[] latArray = new double[lats.size()];
        for (int i = 0; i < latArray.length; i++) latArray[i] = lats.get(i);
        return new Drap(latArray, lons, rows.toArray(new double[0][]), validAt, cause(text));
    }

    // NOAA's own scale: flares from M1, proton events from 10 pfu. Short data delays are routine.
    private static final Pattern FLARE = Pattern.compile("X-RAY Message :\\s*(Moderate|Strong|Severe|Extreme)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROTON = Pattern.compile("Proton Message :\\s*(Minor|Moderate|Strong|Severe|Extreme)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LATE = Pattern.compile("NO NEW X-RAY FLUX FOR (\\d{1,9}) (\\w+)", Pattern.CASE_INSENSITIVE);

    private static String cause(String text) {
        boolean flare = FLARE.matcher(text).find(), proton = PROTON.matcher(text).find();
        if (flare || proton) return (flare && proton ? "flare and proton" : flare ? "flare" : "proton") + " absorption";
        Matcher late = LATE.matcher(text);
        return late.find() && (Integer.parseInt(late.group(1)) > 15
                || !late.group(2).toUpperCase(java.util.Locale.ROOT).startsWith("MIN")) ? "X-ray data late" : null;
    }

    private static double[] numbers(String s) {
        String[] parts = s.trim().split("\\s+");
        double[] values = new double[parts.length];
        for (int i = 0; i < parts.length; i++) values[i] = Double.parseDouble(parts[i]);
        return values;
    }

    /** MHz at a point, from the nearest grid cell. */
    public double mhzAt(double lat, double lon) {
        int r = nearest(lats, lat), c = nearest(lons, lon);
        return mhz[r][c];
    }

    /** The grid is regular: the index follows from its first point and step. */
    private static int nearest(double[] axis, double value) {
        if (axis.length < 2) return 0;
        double step = axis[1] - axis[0];
        int i = (int) Math.round((value - axis[0]) / step);
        return Math.max(0, Math.min(axis.length - 1, i));
    }
}
