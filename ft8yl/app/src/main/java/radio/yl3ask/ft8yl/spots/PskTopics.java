package radio.yl3ask.ft8yl.spots;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Topics on PSK Reporter's MQTT feed (pskr/filter/v2/band/mode/sender/receiver/sender grid/
 * receiver grid/sender country/receiver country) for one user, as its terms ask: our own
 * callsign, and senders in our 4-character grid square and the eight around it.
 */
public final class PskTopics {
    private static final String PREFIX = "pskr/filter/v2/";
    private static final String[][] BANDS = {
            {"1800000", "2000000", "160m"}, {"3500000", "4000000", "80m"}, {"5250000", "5450000", "60m"},
            {"7000000", "7300000", "40m"}, {"10100000", "10150000", "30m"}, {"14000000", "14350000", "20m"},
            {"18068000", "18168000", "17m"}, {"21000000", "21450000", "15m"}, {"24890000", "24990000", "12m"},
            {"28000000", "29700000", "10m"}, {"50000000", "54000000", "6m"}, {"70000000", "71000000", "4m"},
            {"144000000", "148000000", "2m"}, {"430000000", "440000000", "70cm"}};

    private PskTopics() { }

    /** The feed's band name for a dial frequency, or null outside the amateur bands it lists. */
    public static String band(long hz) {
        for (String[] b : BANDS) {
            if (hz >= Long.parseLong(b[0]) && hz <= Long.parseLong(b[1])) return b[2];
        }
        return null;
    }

    /** Callsigns go into topics with "/" written as ".". */
    static String topicCall(String callsign) {
        return callsign.trim().toUpperCase(Locale.ROOT).replace('/', '.');
    }

    /**
     * Topics for spots of {@code callsign} and of senders in and around {@code grid} (at least four
     * characters), on one band and mode. Empty if the band or grid is unknown.
     */
    public static List<String> forUser(String band, String mode, String callsign, String grid) {
        List<String> topics = new ArrayList<>();
        if (band == null || grid == null || grid.length() < 4) return topics;
        String base = PREFIX + band + "/" + mode + "/";
        if (callsign != null && callsign.trim().length() >= 3) topics.add(base + topicCall(callsign) + "/#");
        for (String square : squaresAround(grid.substring(0, 4).toUpperCase(Locale.ROOT))) {
            topics.add(base + "+/+/" + square + "/#");
        }
        return topics;
    }

    /** A grid square and its eight neighbours (wrapping east-west, stopping at the poles). */
    static List<String> squaresAround(String square) {
        int lonIndex = (square.charAt(0) - 'A') * 10 + (square.charAt(2) - '0'); // 0-179, 2 degrees each
        int latIndex = (square.charAt(1) - 'A') * 10 + (square.charAt(3) - '0'); // 0-179, 1 degree each
        Set<String> squares = new LinkedHashSet<>();
        for (int dLat = -1; dLat <= 1; dLat++) {
            int lat = latIndex + dLat;
            if (lat < 0 || lat > 179) continue;
            for (int dLon = -1; dLon <= 1; dLon++) {
                int lon = Math.floorMod(lonIndex + dLon, 180);
                squares.add("" + (char) ('A' + lon / 10) + (char) ('A' + lat / 10) + (lon % 10) + (lat % 10));
            }
        }
        return new ArrayList<>(squares);
    }
}
