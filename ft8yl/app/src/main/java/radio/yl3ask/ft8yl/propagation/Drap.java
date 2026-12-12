package radio.yl3ask.ft8yl.propagation;

import java.util.ArrayList;
import java.util.List;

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

    private Drap(double[] lats, double[] lons, double[][] mhz, String validAt) {
        this.lats = lats;
        this.lons = lons;
        this.mhz = mhz;
        this.validAt = validAt;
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
        return new Drap(latArray, lons, rows.toArray(new double[0][]), validAt);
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
