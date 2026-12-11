package radio.yl3ask.ft8yl.ft8transmit;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * Whether we may answer a directed CQ ("CQ DX", "CQ EU", "CQ JA", "CQ 28"). Auto mode must not
 * call a station whose CQ excludes us.
 */
public final class CqDirected {
    /** Where a station is: continent code (EU, NA...), ITU zone and DXCC prefix. */
    public static final class Place {
        final String continent;
        final int ituZone;
        final String dxcc;

        public Place(String continent, int ituZone, String dxcc) {
            this.continent = continent;
            this.ituZone = ituZone;
            this.dxcc = dxcc;
        }
    }

    private static final Set<String> CONTINENTS =
            new HashSet<>(Arrays.asList("EU", "NA", "SA", "AF", "AS", "OC", "AN"));
    /** Activities open to everyone. */
    private static final Set<String> OPEN =
            new HashSet<>(Arrays.asList("POTA", "SOTA", "WWFF", "IOTA", "TEST", "FD", "RU", "WW", "BU"));

    private CqDirected() { }

    /**
     * @param callsignTo the CQ part as decoded, e.g. "CQ DX"; anything else is not a directed CQ
     * @param me where we are; null if unknown
     * @param caller where the calling station is; null if unknown
     * @param lookup resolves a callsign or prefix to a place, or null
     */
    public static boolean mayAnswer(String callsignTo, Place me, Place caller, Function<String, Place> lookup) {
        if (callsignTo == null) return true;
        String[] parts = callsignTo.trim().toUpperCase(Locale.ROOT).split("\\s+");
        if (parts.length < 2 || !parts[0].equals("CQ")) return true;
        String target = parts[1];
        if (OPEN.contains(target)) return true;
        if (target.matches("[0-9]+")) {
            int number = Integer.parseInt(target);
            // Up to 90 an ITU zone; higher is WSJT-X's "QSY to this frequency", not for auto mode.
            return number >= 1 && number <= 90 && me != null && me.ituZone == number;
        }
        if (me == null) return true; // not knowing where we are, do not filter
        if (target.equals("DX")) {
            return caller == null || caller.continent == null || me.continent == null
                    || !caller.continent.equals(me.continent);
        }
        if (CONTINENTS.contains(target)) return target.equals(me.continent);
        if (target.matches("[A-Z0-9]{1,4}")) {
            Place country = lookup.apply(target);
            if (country != null && country.dxcc != null) return country.dxcc.equals(me.dxcc);
        }
        return true; // an unknown word does not exclude anyone
    }
}
