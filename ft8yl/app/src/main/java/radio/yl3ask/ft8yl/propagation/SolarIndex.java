package radio.yl3ask.ft8yl.propagation;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Solar activity for the CCIR maps from the smoothed F10.7 flux, converted as IRI-2020 and
 * PyIRI do: R12 (12-month smoothed sunspot number) for M(3000)F2, and from it the IG12
 * ionospheric index (sunspot series version 2) for foF2.
 */
public final class SolarIndex {
    public final double f107, r12, ig12;

    public SolarIndex(double f107) {
        this.f107 = f107;
        // F10.7 = 63.75 + 0.728 R12 + 8.9e-4 R12^2
        double a = 8.9e-4, b = 0.728, c = 63.75 - f107;
        this.r12 = Math.max(0, (-b + Math.sqrt(Math.max(0, b * b - 4 * a * c))) / (2 * a));
        this.ig12 = -11.5634 + 1.5332 * r12 - 0.0031 * r12 * r12;
    }

    private static final Pattern MONTH = Pattern.compile(
            "\"time-tag\"\\s*:\\s*\"(\\d{4})-(\\d{2})\"[^}]*?\"predicted_f10\\.7\"\\s*:\\s*(-?[0-9.]+)");

    /**
     * The smoothed F10.7 predicted for a month in NOAA SWPC's predicted-solar-cycle.json, or the
     * nearest month it lists; null if it has none.
     */
    public static Double predictedF107(String json, int year, int month) {
        Matcher m = MONTH.matcher(json);
        Double best = null;
        int bestGap = Integer.MAX_VALUE, wanted = year * 12 + month;
        while (m.find()) {
            double value = Double.parseDouble(m.group(3));
            if (value <= 0) continue;
            int gap = Math.abs(Integer.parseInt(m.group(1)) * 12 + Integer.parseInt(m.group(2)) - wanted);
            if (gap < bestGap) {
                bestGap = gap;
                best = value;
            }
        }
        return best;
    }
}
